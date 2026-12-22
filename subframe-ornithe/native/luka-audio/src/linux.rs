//! Linux: PulseAudio, or PipeWire through its PulseAudio interface (pipewire-pulse, on every current desktop); for the
//! microphone also plain ALSA when neither runs. The libraries are opened while running, so the program starts on a
//! system without them and says what is missing.
//!
//! Desktop sound: every program's stream is recorded by itself (a "monitor stream") and mixed here. The game's own
//! process tree is left out, whichever output each program plays on, and nothing in the sound settings is changed.

use crate::{say, Track};
use std::collections::{HashMap, HashSet, VecDeque};
use std::ffi::{c_char, c_int, c_long, c_uint, c_ulong, c_void, CStr, CString};
use std::path::PathBuf;
use std::ptr::{null, null_mut};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::Duration;

#[repr(C)]
struct Timespec {
    sec: c_long,
    nsec: c_long,
}

extern "C" {
    fn clock_gettime(clock: c_int, out: *mut Timespec) -> c_int;
    fn dlopen(name: *const c_char, flags: c_int) -> *mut c_void;
    fn dlsym(lib: *mut c_void, name: *const c_char) -> *mut c_void;
}

const CLOCK_MONOTONIC: c_int = 1;
const RTLD_NOW: c_int = 2;

/// Like Java's System.nanoTime on Linux.
pub fn now_ns() -> i64 {
    let mut t = Timespec { sec: 0, nsec: 0 };
    unsafe { clock_gettime(CLOCK_MONOTONIC, &mut t) };
    t.sec as i64 * 1_000_000_000 + t.nsec as i64
}

/// Declares a struct of functions taken from a shared library; `open()` is None when the library or one is missing.
macro_rules! library {
    ($name:ident, $file:literal, { $($f:ident: fn($($a:ty),*) $(-> $r:ty)?;)* }) => {
        #[derive(Clone, Copy)]
        struct $name { $($f: unsafe extern "C" fn($($a),*) $(-> $r)?,)* }
        impl $name {
            fn open() -> Option<$name> {
                unsafe {
                    let lib = dlopen(concat!($file, "\0").as_ptr() as *const c_char, RTLD_NOW);
                    if lib.is_null() {
                        return None;
                    }
                    Some($name { $($f: {
                        let p = dlsym(lib, concat!(stringify!($f), "\0").as_ptr() as *const c_char);
                        if p.is_null() {
                            return None;
                        }
                        std::mem::transmute::<*mut c_void, unsafe extern "C" fn($($a),*) $(-> $r)?>(p)
                    },)* })
                }
            }
        }
    };
}

type Ptr = *mut c_void;

#[repr(C)]
struct SampleSpec {
    format: c_int,
    rate: u32,
    channels: u8,
}

#[repr(C)]
struct ChannelMap {
    channels: u8,
    map: [c_int; 32],
}

#[repr(C)]
struct Volume {
    channels: u8,
    values: [u32; 32],
}

#[repr(C)]
struct BufferAttr {
    maxlength: u32,
    tlength: u32,
    prebuf: u32,
    minreq: u32,
    fragsize: u32,
}

// the first fields of the info structs; what comes after them is not read

#[repr(C)]
struct SinkInputInfo {
    index: u32,
    name: *const c_char,
    owner_module: u32,
    client: u32,
    sink: u32,
    spec: SampleSpec,
    map: ChannelMap,
    volume: Volume,
    buffer_usec: u64,
    sink_usec: u64,
    resample_method: *const c_char,
    driver: *const c_char,
    mute: c_int,
    proplist: Ptr,
}

#[repr(C)]
struct SourceInfo {
    name: *const c_char,
    index: u32,
    description: *const c_char,
    spec: SampleSpec,
    map: ChannelMap,
    owner_module: u32,
    volume: Volume,
    mute: c_int,
    monitor_of_sink: u32,
}

#[repr(C)]
struct ClientInfo {
    index: u32,
    name: *const c_char,
    owner_module: u32,
    driver: *const c_char,
    proplist: Ptr,
}

#[repr(C)]
struct ServerInfo {
    user_name: *const c_char,
    host_name: *const c_char,
    server_version: *const c_char,
    server_name: *const c_char,
    spec: SampleSpec,
    default_sink: *const c_char,
    default_source: *const c_char,
}

type InfoCb<T> = extern "C" fn(Ptr, *const T, c_int, Ptr);

library!(Pulse, "libpulse.so.0", {
    pa_mainloop_new: fn() -> Ptr;
    pa_mainloop_free: fn(Ptr);
    pa_mainloop_get_api: fn(Ptr) -> Ptr;
    pa_mainloop_prepare: fn(Ptr, c_int) -> c_int;
    pa_mainloop_poll: fn(Ptr) -> c_int;
    pa_mainloop_dispatch: fn(Ptr) -> c_int;
    pa_context_new: fn(Ptr, *const c_char) -> Ptr;
    pa_context_connect: fn(Ptr, *const c_char, c_int, *const c_void) -> c_int;
    pa_context_disconnect: fn(Ptr);
    pa_context_unref: fn(Ptr);
    pa_context_get_state: fn(Ptr) -> c_int;
    pa_context_errno: fn(Ptr) -> c_int;
    pa_strerror: fn(c_int) -> *const c_char;
    pa_context_subscribe: fn(Ptr, c_uint, *const c_void, Ptr) -> Ptr;
    pa_context_set_subscribe_callback: fn(Ptr, extern "C" fn(Ptr, c_int, u32, Ptr), Ptr);
    pa_context_get_sink_input_info_list: fn(Ptr, InfoCb<SinkInputInfo>, Ptr) -> Ptr;
    pa_context_get_client_info_list: fn(Ptr, InfoCb<ClientInfo>, Ptr) -> Ptr;
    pa_context_get_source_info_list: fn(Ptr, InfoCb<SourceInfo>, Ptr) -> Ptr;
    pa_context_get_server_info: fn(Ptr, extern "C" fn(Ptr, *const ServerInfo, Ptr), Ptr) -> Ptr;
    pa_operation_unref: fn(Ptr);
    pa_proplist_gets: fn(Ptr, *const c_char) -> *const c_char;
    pa_stream_new: fn(Ptr, *const c_char, *const SampleSpec, *const c_void) -> Ptr;
    pa_stream_set_monitor_stream: fn(Ptr, u32) -> c_int;
    pa_stream_connect_record: fn(Ptr, *const c_char, *const BufferAttr, c_int) -> c_int;
    pa_stream_disconnect: fn(Ptr) -> c_int;
    pa_stream_unref: fn(Ptr);
    pa_stream_get_state: fn(Ptr) -> c_int;
    pa_stream_readable_size: fn(Ptr) -> usize;
    pa_stream_peek: fn(Ptr, *mut *const c_void, *mut usize) -> c_int;
    pa_stream_drop: fn(Ptr) -> c_int;
    pa_stream_get_latency: fn(Ptr, *mut u64, *mut c_int) -> c_int;
});

library!(Alsa, "libasound.so.2", {
    snd_pcm_open: fn(*mut Ptr, *const c_char, c_int, c_int) -> c_int;
    snd_pcm_set_params: fn(Ptr, c_int, c_int, c_uint, c_uint, c_int, c_uint) -> c_int;
    snd_pcm_start: fn(Ptr) -> c_int;
    snd_pcm_wait: fn(Ptr, c_int) -> c_int;
    snd_pcm_readi: fn(Ptr, *mut c_void, c_ulong) -> c_long;
    snd_pcm_delay: fn(Ptr, *mut c_long) -> c_int;
    snd_pcm_recover: fn(Ptr, c_int, c_int) -> c_int;
    snd_pcm_close: fn(Ptr) -> c_int;
    snd_strerror: fn(c_int) -> *const c_char;
    snd_device_name_hint: fn(c_int, *const c_char, *mut *mut Ptr) -> c_int;
    snd_device_name_get_hint: fn(Ptr, *const c_char) -> *mut c_char;
    snd_device_name_free_hint: fn(*mut Ptr) -> c_int;
});

const NONE: u32 = u32::MAX;
const CONTEXT_READY: c_int = 4;
const NO_AUTOSPAWN: c_int = 1;
const STREAM_READY: c_int = 2;
const FORMAT_S16LE: c_int = 3;
const INTERPOLATE_TIMING: c_int = 0x2;
const AUTO_TIMING_UPDATE: c_int = 0x8;
const ADJUST_LATENCY: c_int = 0x2000;
const SUBSCRIBE_SOURCE_INPUT_SERVER: c_uint = 0x2 | 0x4 | 0x80;

const NO_SERVER: &str = "no sound server answers: PipeWire (with pipewire-pulse) or PulseAudio has to run";

unsafe fn text(p: *const c_char) -> String {
    if p.is_null() {
        String::new()
    } else {
        CStr::from_ptr(p).to_string_lossy().into_owned()
    }
}

unsafe fn property(pulse: &Pulse, list: Ptr, key: &CStr) -> Option<u32> {
    if list.is_null() {
        return None;
    }
    text((pulse.pa_proplist_gets)(list, key.as_ptr())).trim().parse().ok()
}

// ---- mixing ----

/// The samples of a track that can still change: sources add at their own times, and what is old enough is written.
struct Mix {
    track: Track,
    waiting: VecDeque<i32>,
}

impl Mix {
    fn new(name: &'static str, channels: usize, dir: PathBuf, t0: i64) -> Mix {
        Mix { track: Track { name, channels, dir, t0, written: 0, file: None }, waiting: VecDeque::new() }
    }

    fn add(&mut self, at: i64, samples: &[i16]) {
        let ch = self.track.channels as i64;
        let first = (at - self.track.written as i64) * ch;
        if first > 5 * 48000 * ch {
            return; // a clock that jumped
        }
        let end = first + samples.len() as i64;
        if end > self.waiting.len() as i64 {
            self.waiting.resize(end as usize, 0);
        }
        for (i, s) in samples.iter().enumerate() {
            let p = first + i as i64;
            if p >= 0 {
                self.waiting[p as usize] += *s as i32;
            }
        }
    }

    /// Writes everything up to this time; where nothing played, silence.
    fn write_until(&mut self, ns: i64) {
        let n = self.track.frame_at(ns) - self.track.written as i64;
        if n <= 0 {
            return;
        }
        let have = (n as usize * self.track.channels).min(self.waiting.len());
        let bytes: Vec<u8> =
            self.waiting.drain(..have).flat_map(|v| (v.clamp(-32768, 32767) as i16).to_le_bytes()).collect();
        self.track.write(&bytes);
        self.track.pad_to(self.track.written + (n as u64 - (have / self.track.channels) as u64));
    }
}

/// Where a source's next buffer goes. The reported times shake by a few ms, so they only steer: a small steady error
/// (the sound card's clock drifting) is taken out one frame per buffer, a real gap at once.
struct Clock {
    next: Option<i64>,
    error: f64,
}

impl Clock {
    fn new() -> Clock {
        Clock { next: None, error: 0.0 }
    }

    /// Puts interleaved samples whose first frame was captured at `ns` into the mix.
    fn put(&mut self, mix: &mut Mix, ns: i64, samples: &mut Vec<i16>) {
        let ch = mix.track.channels;
        let said = mix.track.frame_at(ns);
        let at = match self.next {
            Some(next) if (said - next).abs() < 4800 => {
                self.error += ((said - next) as f64 - self.error) * 0.05;
                if self.error > 96.0 && samples.len() >= ch {
                    let last = samples[samples.len() - ch..].to_vec();
                    samples.extend(last);
                    self.error -= 1.0;
                } else if self.error < -96.0 && samples.len() > ch {
                    samples.truncate(samples.len() - ch);
                    self.error += 1.0;
                }
                next
            }
            _ => {
                self.error = 0.0;
                said
            }
        };
        mix.add(at, samples);
        self.next = Some(at + (samples.len() / ch) as i64);
    }
}

// ---- PulseAudio / PipeWire ----

/// What the server's answers fill in.
struct Answers {
    pulse: Pulse,
    changed: bool,
    clients: HashMap<u32, u32>,
    clients_done: bool,
    /// (stream, client, process ids it names)
    inputs: Vec<(u32, u32, Vec<u32>)>,
    inputs_done: bool,
    sources: Vec<(String, String)>,
    sources_done: bool,
    default_source: Option<String>,
}

extern "C" fn on_change(_c: Ptr, _event: c_int, _index: u32, data: Ptr) {
    unsafe { (*(data as *mut Answers)).changed = true };
}

unsafe fn process_ids(pulse: &Pulse, list: Ptr) -> Vec<u32> {
    [c"application.process.id", c"pipewire.sec.pid"].iter().filter_map(|k| property(pulse, list, k)).collect()
}

extern "C" fn on_client(_c: Ptr, info: *const ClientInfo, end: c_int, data: Ptr) {
    unsafe {
        let a = &mut *(data as *mut Answers);
        if end != 0 || info.is_null() {
            a.clients_done = true;
        } else if let Some(pid) = property(&a.pulse, (*info).proplist, c"application.process.id") {
            a.clients.insert((*info).index, pid);
        }
    }
}

extern "C" fn on_input(_c: Ptr, info: *const SinkInputInfo, end: c_int, data: Ptr) {
    unsafe {
        let a = &mut *(data as *mut Answers);
        if end != 0 || info.is_null() {
            a.inputs_done = true;
        } else {
            let pids = process_ids(&a.pulse, (*info).proplist);
            a.inputs.push(((*info).index, (*info).client, pids));
        }
    }
}

extern "C" fn on_source(_c: Ptr, info: *const SourceInfo, end: c_int, data: Ptr) {
    unsafe {
        let a = &mut *(data as *mut Answers);
        if end != 0 || info.is_null() {
            a.sources_done = true;
        } else if (*info).monitor_of_sink == NONE {
            a.sources.push((text((*info).name), text((*info).description)));
        }
    }
}

extern "C" fn on_server(_c: Ptr, info: *const ServerInfo, data: Ptr) {
    unsafe {
        let name = if info.is_null() { String::new() } else { text((*info).default_source) };
        (*(data as *mut Answers)).default_source = Some(name);
    }
}

/// A connection to the sound server.
struct Server {
    pulse: Pulse,
    main: Ptr,
    context: Ptr,
    answers: Box<Answers>,
}

impl Server {
    fn connect(pulse: Pulse) -> Result<Server, String> {
        unsafe {
            let main = (pulse.pa_mainloop_new)();
            let context = (pulse.pa_context_new)((pulse.pa_mainloop_get_api)(main), c"luka".as_ptr());
            let mut s = Server {
                pulse,
                main,
                context,
                answers: Box::new(Answers {
                    pulse,
                    changed: true,
                    clients: HashMap::new(),
                    clients_done: false,
                    inputs: Vec::new(),
                    inputs_done: false,
                    sources: Vec::new(),
                    sources_done: false,
                    default_source: None,
                }),
            };
            if (pulse.pa_context_connect)(context, null(), NO_AUTOSPAWN, null()) < 0 {
                return Err(NO_SERVER.to_string());
            }
            let give_up = now_ns() + 5_000_000_000;
            while (pulse.pa_context_get_state)(context) != CONTEXT_READY {
                if !s.alive() || now_ns() > give_up {
                    let why = text((pulse.pa_strerror)((pulse.pa_context_errno)(context)));
                    return Err(format!("{NO_SERVER} ({why})"));
                }
                s.step(50);
            }
            Ok(s)
        }
    }

    fn alive(&self) -> bool {
        unsafe { (1..=CONTEXT_READY).contains(&(self.pulse.pa_context_get_state)(self.context)) }
    }

    fn data(&mut self) -> Ptr {
        &mut *self.answers as *mut Answers as Ptr
    }

    /// Handles what arrived, waiting at most this long for something.
    fn step(&mut self, ms: i32) {
        unsafe {
            if (self.pulse.pa_mainloop_prepare)(self.main, ms * 1000) < 0
                || (self.pulse.pa_mainloop_poll)(self.main) < 0
                || (self.pulse.pa_mainloop_dispatch)(self.main) < 0
            {
                thread::sleep(Duration::from_millis(ms as u64));
            }
        }
    }

    fn forget(&self, operation: Ptr) {
        if !operation.is_null() {
            unsafe { (self.pulse.pa_operation_unref)(operation) };
        }
    }

    fn watch(&mut self) {
        let data = self.data();
        unsafe {
            (self.pulse.pa_context_set_subscribe_callback)(self.context, on_change, data);
            let op = (self.pulse.pa_context_subscribe)(self.context, SUBSCRIBE_SOURCE_INPUT_SERVER, null(), null_mut());
            self.forget(op);
        }
    }

    fn ask_streams(&mut self) {
        self.answers.clients.clear();
        self.answers.inputs.clear();
        self.answers.clients_done = false;
        self.answers.inputs_done = false;
        let data = self.data();
        unsafe {
            let op = (self.pulse.pa_context_get_client_info_list)(self.context, on_client, data);
            self.forget(op);
            let op = (self.pulse.pa_context_get_sink_input_info_list)(self.context, on_input, data);
            self.forget(op);
        }
    }

    /// The microphones as (name, shown name), and the default one's name.
    fn sources(&mut self) -> (Vec<(String, String)>, String) {
        self.answers.sources.clear();
        self.answers.sources_done = false;
        self.answers.default_source = None;
        let data = self.data();
        unsafe {
            let op = (self.pulse.pa_context_get_source_info_list)(self.context, on_source, data);
            self.forget(op);
            let op = (self.pulse.pa_context_get_server_info)(self.context, on_server, data);
            self.forget(op);
        }
        let give_up = now_ns() + 3_000_000_000;
        while (!self.answers.sources_done || self.answers.default_source.is_none()) && self.alive() && now_ns() < give_up {
            self.step(50);
        }
        (self.answers.sources.clone(), self.answers.default_source.clone().unwrap_or_default())
    }

    /// A recording stream: of one program's stream, or of a microphone.
    fn record(&self, name: &CStr, channels: usize, input: Option<u32>, source: Option<&str>) -> Option<Stream> {
        let spec = SampleSpec { format: FORMAT_S16LE, rate: 48000, channels: channels as u8 };
        let attr =
            BufferAttr { maxlength: NONE, tlength: NONE, prebuf: NONE, minreq: NONE, fragsize: (960 * channels * 2) as u32 };
        let device = source.and_then(|s| CString::new(s).ok());
        unsafe {
            let stream = (self.pulse.pa_stream_new)(self.context, name.as_ptr(), &spec, null());
            if stream.is_null() {
                return None;
            }
            let s = Stream { pulse: self.pulse, stream, clock: Clock::new() };
            if let Some(i) = input {
                if (self.pulse.pa_stream_set_monitor_stream)(stream, i) < 0 {
                    return None;
                }
            }
            let flags = INTERPOLATE_TIMING | AUTO_TIMING_UPDATE | ADJUST_LATENCY;
            let device = device.as_ref().map_or(null(), |d| d.as_ptr());
            if (self.pulse.pa_stream_connect_record)(stream, device, &attr, flags) < 0 {
                return None;
            }
            Some(s)
        }
    }
}

impl Drop for Server {
    fn drop(&mut self) {
        unsafe {
            (self.pulse.pa_context_disconnect)(self.context);
            (self.pulse.pa_context_unref)(self.context);
            (self.pulse.pa_mainloop_free)(self.main);
        }
    }
}

struct Stream {
    pulse: Pulse,
    stream: Ptr,
    clock: Clock,
}

impl Stream {
    /// Moves what was recorded into the mix. False when the stream has ended.
    fn read(&mut self, mix: &mut Mix) -> bool {
        unsafe {
            match (self.pulse.pa_stream_get_state)(self.stream) {
                STREAM_READY => {}
                0 | 1 => return true,
                _ => return false,
            }
            loop {
                let size = (self.pulse.pa_stream_readable_size)(self.stream);
                if size == 0 || size == usize::MAX {
                    return true;
                }
                let (mut data, mut n): (*const c_void, usize) = (null(), 0);
                if (self.pulse.pa_stream_peek)(self.stream, &mut data, &mut n) < 0 || n == 0 {
                    return true;
                }
                if !data.is_null() {
                    let bytes = std::slice::from_raw_parts(data as *const u8, n);
                    let mut samples: Vec<i16> =
                        bytes.chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]])).collect();
                    // how long ago the next unread frame was captured (negative: it is still to be heard)
                    let (mut us, mut negative) = (0u64, 0);
                    let known = (self.pulse.pa_stream_get_latency)(self.stream, &mut us, &mut negative) >= 0;
                    let ago = if !known {
                        (samples.len() / mix.track.channels) as i64 * 1_000_000_000 / 48000
                    } else if negative != 0 {
                        -(us as i64 * 1000)
                    } else {
                        us as i64 * 1000
                    };
                    self.clock.put(mix, now_ns() - ago, &mut samples);
                }
                (self.pulse.pa_stream_drop)(self.stream);
            }
        }
    }
}

impl Drop for Stream {
    fn drop(&mut self) {
        unsafe {
            (self.pulse.pa_stream_disconnect)(self.stream);
            (self.pulse.pa_stream_unref)(self.stream);
        }
    }
}

/// Whether a process is the game or was started by it.
fn belongs_to(mut pid: u32, game: u32) -> bool {
    for _ in 0..64 {
        if pid == game {
            return true;
        }
        if pid <= 1 {
            return false;
        }
        // "pid (name) state parent ...": the name may hold spaces and brackets
        let Ok(stat) = std::fs::read_to_string(format!("/proc/{pid}/stat")) else { return false };
        let parent = stat.rsplit(')').next().and_then(|r| r.split_whitespace().nth(1)).and_then(|p| p.parse().ok());
        match parent {
            Some(p) => pid = p,
            None => return false,
        }
    }
    false
}

/// Written this long after it was heard: late buffers still find their place (Java waits 0.45 s before it reads).
const HOLD_NS: i64 = 300_000_000;

fn pause(stop: &AtomicBool, mix: &mut Mix) {
    for _ in 0..20 {
        if stop.load(Ordering::Relaxed) {
            return;
        }
        thread::sleep(Duration::from_millis(100));
        mix.write_until(now_ns() - HOLD_NS);
    }
}

fn desktop(game: u32, mut mix: Mix, stop: Arc<AtomicBool>) {
    let Some(pulse) = Pulse::open() else {
        say("ERR desktop libpulse is missing: install PipeWire (with pipewire-pulse) or PulseAudio");
        return;
    };
    let mut told = false;
    while !stop.load(Ordering::Relaxed) {
        let mut server = match Server::connect(pulse) {
            Ok(s) => s,
            Err(e) => {
                if !told {
                    say(&format!("ERR desktop {e}"));
                    told = true;
                }
                pause(&stop, &mut mix);
                continue;
            }
        };
        say("OK desktop");
        told = false;
        server.watch();
        let mut streams: HashMap<u32, Stream> = HashMap::new();
        let mut refused: HashSet<u32> = HashSet::new();
        let mut asking = false;
        let mut asked = 0i64;
        while !stop.load(Ordering::Relaxed) && server.alive() {
            server.step(20);
            let now = now_ns();
            if !asking && (server.answers.changed || now - asked > 5_000_000_000) {
                server.answers.changed = false;
                server.ask_streams();
                asking = true;
                asked = now;
            }
            if asking && server.answers.clients_done && server.answers.inputs_done {
                asking = false;
                let inputs = std::mem::take(&mut server.answers.inputs);
                streams.retain(|i, _| inputs.iter().any(|x| x.0 == *i));
                refused.retain(|i| inputs.iter().any(|x| x.0 == *i));
                for (index, client, mut pids) in inputs {
                    if streams.contains_key(&index) || refused.contains(&index) {
                        continue;
                    }
                    pids.extend(server.answers.clients.get(&client));
                    if pids.iter().any(|p| belongs_to(*p, game)) {
                        refused.insert(index);
                        continue;
                    }
                    if let Some(s) = server.record(c"Desktop sound", mix.track.channels, Some(index), None) {
                        streams.insert(index, s);
                    }
                }
            } else if asking && now - asked > 3_000_000_000 {
                asking = false;
            }
            streams.retain(|index, s| {
                let on = s.read(&mut mix);
                if !on {
                    refused.insert(*index); // refused by the server, or its program stopped: not asked for again
                }
                on
            });
            mix.write_until(now - HOLD_NS);
        }
        drop(streams);
        drop(server);
    }
    mix.write_until(now_ns() - HOLD_NS);
}

fn microphone(id: String, mut mix: Mix, stop: Arc<AtomicBool>) {
    if let Some(device) = id.strip_prefix("alsa:") {
        return alsa(device, mix, stop);
    }
    let Some(pulse) = Pulse::open() else {
        return alsa("default", mix, stop);
    };
    let mut told = false;
    while !stop.load(Ordering::Relaxed) {
        let problem = match Server::connect(pulse) {
            Err(e) => {
                if id == "default" && !told && Alsa::open().is_some_and(|a| Pcm::open(&a, "default").is_ok()) {
                    return alsa("default", mix, stop);
                }
                e
            }
            Ok(mut server) => {
                let (all, default) = server.sources();
                let wanted = if id == "default" { default } else { id.clone() };
                if !all.iter().any(|s| s.0 == wanted) {
                    // no microphone makes the server name an output's monitor as the default: that is the desktop
                    if all.is_empty() { "no microphone found".to_string() } else { format!("{wanted} is not plugged in") }
                } else {
                    // the default is asked for by leaving the name out: the server then follows a changed default
                    let name = if id == "default" { None } else { Some(id.as_str()) };
                    match server.record(c"Microphone", mix.track.channels, None, name) {
                        None => "the sound server refused the microphone".to_string(),
                        Some(mut stream) => {
                            let started = now_ns();
                            let mut said = false;
                            while !stop.load(Ordering::Relaxed) && server.alive() && stream.read(&mut mix) {
                                if !said && stream.clock.next.is_some() {
                                    said = true;
                                    told = false;
                                    say("OK mic");
                                }
                                server.step(20);
                                mix.write_until(now_ns() - HOLD_NS);
                            }
                            if stop.load(Ordering::Relaxed) || now_ns() - started > 5_000_000_000 {
                                continue; // unplugged or moved: open it again
                            }
                            "the microphone stopped at once".to_string()
                        }
                    }
                }
            }
        };
        if !told {
            say(&format!("ERR mic {problem}"));
            told = true;
        }
        pause(&stop, &mut mix);
    }
    mix.write_until(now_ns() - HOLD_NS);
}

// ---- ALSA ----

struct Pcm {
    alsa: Alsa,
    pcm: Ptr,
}

impl Pcm {
    fn open(alsa: &Alsa, device: &str) -> Result<Pcm, String> {
        let name = CString::new(device).map_err(|e| e.to_string())?;
        unsafe {
            let mut pcm: Ptr = null_mut();
            // capture, without waiting for a device another program holds
            let r = (alsa.snd_pcm_open)(&mut pcm, name.as_ptr(), 1, 1);
            if r < 0 {
                return Err(text((alsa.snd_strerror)(r)));
            }
            let p = Pcm { alsa: *alsa, pcm };
            // s16le, interleaved, mono, 48 kHz (resampled when needed), 100 ms
            let r = (alsa.snd_pcm_set_params)(pcm, 2, 3, 1, 48000, 1, 100_000);
            if r < 0 {
                return Err(text((alsa.snd_strerror)(r)));
            }
            Ok(p)
        }
    }
}

impl Drop for Pcm {
    fn drop(&mut self) {
        unsafe { (self.alsa.snd_pcm_close)(self.pcm) };
    }
}

fn alsa(device: &str, mut mix: Mix, stop: Arc<AtomicBool>) {
    let Some(lib) = Alsa::open() else {
        say("ERR mic neither PipeWire, PulseAudio nor ALSA was found");
        return;
    };
    let mut told = false;
    while !stop.load(Ordering::Relaxed) {
        match Pcm::open(&lib, device) {
            Err(e) => {
                if !told {
                    say(&format!("ERR mic {e}"));
                    told = true;
                }
                pause(&stop, &mut mix);
            }
            Ok(p) => {
                say("OK mic");
                told = false;
                let mut clock = Clock::new();
                let mut buf = vec![0i16; 960];
                unsafe { (lib.snd_pcm_start)(p.pcm) };
                while !stop.load(Ordering::Relaxed) {
                    unsafe {
                        (lib.snd_pcm_wait)(p.pcm, 50);
                        let mut waiting: c_long = 0;
                        let known = (lib.snd_pcm_delay)(p.pcm, &mut waiting) >= 0;
                        let n = (lib.snd_pcm_readi)(p.pcm, buf.as_mut_ptr() as *mut c_void, buf.len() as c_ulong);
                        if n > 0 {
                            let ago = if known { waiting.max(n) } else { n } * 1_000_000_000 / 48000;
                            let mut samples = buf[..n as usize].to_vec();
                            clock.put(&mut mix, now_ns() - ago, &mut samples);
                        } else if n < 0 && n != -11 {
                            if (lib.snd_pcm_recover)(p.pcm, n as c_int, 1) < 0 {
                                break;
                            }
                            (lib.snd_pcm_start)(p.pcm);
                        }
                    }
                    mix.write_until(now_ns() - HOLD_NS);
                }
                drop(p);
                if !stop.load(Ordering::Relaxed) {
                    pause(&stop, &mut mix);
                }
            }
        }
    }
    mix.write_until(now_ns() - HOLD_NS);
}

fn alsa_devices() {
    let Some(lib) = Alsa::open() else { return };
    unsafe {
        let mut hints: *mut Ptr = null_mut();
        if (lib.snd_device_name_hint)(-1, c"pcm".as_ptr(), &mut hints) < 0 || hints.is_null() {
            return;
        }
        let mut p = hints;
        while !(*p).is_null() {
            let get = |key: &CStr| text((lib.snd_device_name_get_hint)(*p, key.as_ptr()));
            let (name, about, way) = (get(c"NAME"), get(c"DESC"), get(c"IOID"));
            // one entry per input: plughw converts whatever the device records
            if name.starts_with("plughw:") && way != "Output" && Pcm::open(&lib, &name).is_ok() {
                say(&format!("mic\talsa:{name}\t{}", clean(about.lines().next().unwrap_or(&name))));
            }
            p = p.add(1);
        }
        (lib.snd_device_name_free_hint)(hints);
    }
}

// ---- used by main.rs ----

fn clean(s: &str) -> String {
    s.replace(['\t', '\n', '\r'], " ")
}

pub fn devices() {
    if let Some(Ok(mut server)) = Pulse::open().map(Server::connect) {
        let (all, default) = server.sources();
        if all.iter().any(|s| s.0 == default) {
            say(&format!("default\t{default}"));
        }
        for (name, about) in all {
            say(&format!("mic\t{name}\t{}", clean(if about.is_empty() { &name } else { &about })));
        }
    } else {
        alsa_devices();
    }
}

/// Starts recording: one thread per track.
pub fn start(game: Option<u32>, mic: Option<String>, dir: PathBuf, t0: i64, stop: Arc<AtomicBool>) -> Vec<JoinHandle<()>> {
    let mut threads = Vec::new();
    if let Some(pid) = game {
        let (mix, s) = (Mix::new("desktop", 2, dir.clone(), t0), stop.clone());
        threads.push(thread::spawn(move || desktop(pid, mix, s)));
    }
    if let Some(id) = mic {
        let mix = Mix::new("mic", 1, dir, t0);
        threads.push(thread::spawn(move || microphone(id, mix, stop)));
    }
    threads
}
