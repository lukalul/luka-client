//! SubFrame's audio helper (Windows).
//!
//! `luka-audio devices` lists the microphones: `default\t<id>` then one `mic\t<id>\t<name>` line each.
//!
//! `luka-audio capture --dir <dir> [--desktop <pid>] [--mic <id|default>]` records until stdin closes or reads `quit`:
//! - desktop: every program's sound except the process tree of <pid> (the game, whose own sounds are rebuilt
//!   from the recording), 48 kHz stereo s16le;
//! - mic: the chosen microphone, 48 kHz mono s16le.
//!
//! Each track is written as `<track>-<n>.raw` files of exactly 10 seconds (480000 frames), so frame f of the track is
//! at T0 + f / 48000 s, where T0 is printed first as `T0 <ns>` on the same clock as Java's System.nanoTime (the
//! performance counter). Every captured buffer carries the counter time of its first frame: the track is padded with
//! silence or trimmed to keep each buffer at its time, which also takes out the sound card clock's drift. While a
//! source plays nothing (loopback then sends no buffers) the track is filled with silence up to a quarter second ago.

use std::fs::File;
use std::io::{BufRead, Write};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread;
use std::time::Duration;
use wasapi::*;

const RATE: i128 = 48000;
const SEG: u64 = 480_000;
/// Buffers within this many frames (5 ms) of their place are written as they come.
const TOLERANCE: i64 = 240;

extern "system" {
    fn QueryPerformanceCounter(count: *mut i64) -> i32;
    fn QueryPerformanceFrequency(freq: *mut i64) -> i32;
}

fn freq() -> i64 {
    let mut f = 0i64;
    unsafe { QueryPerformanceFrequency(&mut f) };
    f.max(1)
}

/// Like Java's System.nanoTime on Windows: counter / frequency * 1e9.
fn now_ns() -> i64 {
    let mut c = 0i64;
    unsafe { QueryPerformanceCounter(&mut c) };
    ((c as f64 / freq() as f64) * 1e9) as i64
}

fn say(line: &str) {
    let out = std::io::stdout();
    let mut o = out.lock();
    let _ = writeln!(o, "{line}");
    let _ = o.flush();
}

struct Track {
    name: &'static str,
    channels: usize,
    dir: PathBuf,
    t0: i64,
    written: u64,
    file: Option<(u64, File)>,
}

impl Track {
    fn bpf(&self) -> usize {
        self.channels * 2
    }

    fn write(&mut self, mut data: &[u8]) {
        let bpf = self.bpf();
        while data.len() >= bpf {
            let seg = self.written / SEG;
            if self.file.as_ref().map(|f| f.0) != Some(seg) {
                let path = self.dir.join(format!("{}-{:06}.raw", self.name, seg));
                self.file = File::create(&path).ok().map(|f| (seg, f));
            }
            let room = (SEG - self.written % SEG) as usize;
            let n = (data.len() / bpf).min(room);
            if let Some((_, f)) = self.file.as_mut() {
                let _ = f.write_all(&data[..n * bpf]);
            }
            self.written += n as u64;
            data = &data[n * bpf..];
        }
    }

    fn pad_to(&mut self, frame: u64) {
        let zeros = vec![0u8; 4800 * self.bpf()];
        while self.written < frame {
            let n = ((frame - self.written) as usize).min(4800);
            self.write(&zeros[..n * self.bpf()]);
        }
    }

    fn frame_at(&self, ns: i64) -> i64 {
        (((ns - self.t0) as i128 * RATE) / 1_000_000_000) as i64
    }

    /// A buffer whose first frame was captured at `at` ns.
    fn place(&mut self, at: i64, data: &[u8]) {
        let bpf = self.bpf();
        let n = (data.len() / bpf) as i64;
        let target = self.frame_at(at);
        let w = self.written as i64;
        if target + n <= w || target + n <= 0 {
            return;
        }
        let diff = target - w;
        if diff > TOLERANCE {
            self.pad_to(target as u64);
            self.write(data);
        } else if diff < -TOLERANCE || target < 0 {
            let skip = (w - target).max(-target).max(0) as usize;
            self.write(&data[(skip * bpf).min(data.len())..]);
        } else {
            self.write(data);
        }
    }

    /// Nothing came for a while: silence up to a quarter second ago.
    fn fill_idle(&mut self) {
        let f = self.frame_at(now_ns() - 250_000_000);
        if f > self.written as i64 {
            self.pad_to(f as u64);
        }
    }
}

fn open_client(source: &Source) -> Result<(AudioClient, usize), Box<dyn std::error::Error>> {
    let (mut client, channels) = match source {
        Source::Desktop(pid) => (AudioClient::new_application_loopback_client(*pid, false)?, 2),
        Source::Mic(id) => {
            let en = DeviceEnumerator::new()?;
            let dev = if id == "default" { en.get_default_device(Direction::Capture)? } else { en.get_device(id)? };
            (dev.get_iaudioclient()?, 1)
        }
    };
    let fmt = WaveFormat::new(16, 16, SampleType::Int, 48000, channels, None);
    let mode = StreamMode::EventsShared { autoconvert: true, buffer_duration_hns: 200_000 };
    client.initialize_client(&fmt, Direction::Capture, mode, None)?;
    Ok((client, channels))
}

enum Source {
    Desktop(u32),
    Mic(String),
}

fn run(source: Source, name: &'static str, dir: PathBuf, t0: i64, stop: Arc<AtomicBool>) {
    let _ = initialize_mta();
    let mut track = Track { name, channels: if name == "mic" { 1 } else { 2 }, dir, t0, written: 0, file: None };
    let mut failures = 0;
    while !stop.load(Ordering::Relaxed) {
        let (client, channels) = match open_client(&source) {
            Ok(c) => c,
            Err(e) => {
                if failures == 0 {
                    say(&format!("ERR {name} {e}"));
                }
                failures += 1;
                for _ in 0..20 {
                    if stop.load(Ordering::Relaxed) {
                        return;
                    }
                    track.fill_idle();
                    thread::sleep(Duration::from_millis(100));
                }
                continue;
            }
        };
        track.channels = channels;
        let (event, capture) = match (client.set_get_eventhandle(), client.get_audiocaptureclient()) {
            (Ok(e), Ok(c)) => (e, c),
            _ => {
                thread::sleep(Duration::from_millis(500));
                continue;
            }
        };
        if client.start_stream().is_err() {
            thread::sleep(Duration::from_millis(500));
            continue;
        }
        say(&format!("OK {name}"));
        failures = 0;
        let mut buf = vec![0u8; 48000 * track.bpf()];
        let mut broken = false;
        while !stop.load(Ordering::Relaxed) && !broken {
            let _ = event.wait_for_event(100);
            loop {
                match capture.get_next_packet_size() {
                    Ok(Some(0)) | Ok(None) => break,
                    Ok(Some(_)) => {}
                    Err(_) => {
                        broken = true;
                        break;
                    }
                }
                match capture.read_from_device(&mut buf) {
                    Ok((0, _)) => break,
                    Ok((n, info)) => {
                        let len = n as usize * track.bpf();
                        // the buffer's time: the counter position WASAPI gives (100 ns units), else now minus its length
                        let at = if info.timestamp > 0 && !info.flags.timestamp_error {
                            (info.timestamp as i128 * 100) as i64
                        } else {
                            now_ns() - (n as i64 * 1_000_000_000 / 48000)
                        };
                        track.place(at, &buf[..len]);
                    }
                    Err(_) => {
                        broken = true;
                        break;
                    }
                }
            }
            track.fill_idle();
        }
        let _ = client.stop_stream();
    }
    track.fill_idle();
}

fn devices() {
    let _ = initialize_mta();
    let Ok(en) = DeviceEnumerator::new() else { return };
    if let Ok(d) = en.get_default_device(Direction::Capture) {
        if let Ok(id) = d.get_id() {
            say(&format!("default\t{id}"));
        }
    }
    if let Ok(list) = en.get_device_collection(Direction::Capture) {
        for d in &list {
            let Ok(d) = d else { continue };
            if !matches!(d.get_state(), Ok(DeviceState::Active)) {
                continue;
            }
            if let (Ok(id), Ok(name)) = (d.get_id(), d.get_friendlyname()) {
                say(&format!("mic\t{id}\t{}", name.replace(['\t', '\n'], " ")));
            }
        }
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.get(1).map(String::as_str) == Some("devices") {
        devices();
        return;
    }
    let mut dir = None;
    let mut desktop = None;
    let mut mic = None;
    let mut i = 2;
    while i + 1 < args.len() {
        match args[i].as_str() {
            "--dir" => dir = Some(PathBuf::from(&args[i + 1])),
            "--desktop" => desktop = args[i + 1].parse::<u32>().ok(),
            "--mic" => mic = Some(args[i + 1].clone()),
            _ => {}
        }
        i += 2;
    }
    let (Some(dir), true) = (dir, args.get(1).map(String::as_str) == Some("capture")) else {
        eprintln!("usage: luka-audio devices | capture --dir <dir> [--desktop <pid>] [--mic <id|default>]");
        std::process::exit(2);
    };
    let _ = std::fs::create_dir_all(&dir);
    let t0 = now_ns();
    say(&format!("T0 {t0}"));
    let stop = Arc::new(AtomicBool::new(false));
    let mut threads = Vec::new();
    if let Some(pid) = desktop {
        let (d, s) = (dir.clone(), stop.clone());
        threads.push(thread::spawn(move || run(Source::Desktop(pid), "desktop", d, t0, s)));
    }
    if let Some(id) = mic {
        let (d, s) = (dir.clone(), stop.clone());
        threads.push(thread::spawn(move || run(Source::Mic(id), "mic", d, t0, s)));
    }
    say(&format!("NOW {}", now_ns()));
    let stdin = std::io::stdin();
    for line in stdin.lock().lines() {
        match line {
            Ok(l) if l.trim() == "quit" => break,
            Ok(l) if l.trim() == "now" => say(&format!("NOW {}", now_ns())),
            Ok(_) => {}
            Err(_) => break,
        }
    }
    stop.store(true, Ordering::Relaxed);
    for t in threads {
        let _ = t.join();
    }
    say("DONE");
}
