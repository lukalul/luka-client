//! SubFrame's audio helper (Windows: WASAPI, see windows.rs; Linux: PulseAudio or PipeWire, see linux.rs).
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
//! performance counter on Windows, CLOCK_MONOTONIC on Linux). Every captured buffer carries the time of its first
//! frame: the track is padded with silence or trimmed to keep each buffer at its time, which also takes out the sound
//! card clock's drift. While a source plays nothing the track is filled with silence up to about a quarter second ago.

use std::fs::File;
use std::io::{BufRead, Write};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

#[cfg(windows)]
mod windows;
#[cfg(windows)]
use windows as system;

#[cfg(target_os = "linux")]
mod linux;
#[cfg(target_os = "linux")]
use linux as system;

use system::now_ns;

const RATE: i128 = 48000;
const SEG: u64 = 480_000;
#[cfg(windows)]
/// Buffers within this many frames (5 ms) of their place are written as they come.
const TOLERANCE: i64 = 240;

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
}

#[cfg(windows)]
impl Track {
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

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.get(1).map(String::as_str) == Some("devices") {
        system::devices();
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
    let threads = system::start(desktop, mic, dir, t0, stop.clone());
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
