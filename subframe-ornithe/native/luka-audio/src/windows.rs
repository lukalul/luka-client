//! Windows: WASAPI. Desktop sound is the loopback of every process outside the game's own process tree.

use crate::{say, Track};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::Duration;
use wasapi::*;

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
pub fn now_ns() -> i64 {
    let mut c = 0i64;
    unsafe { QueryPerformanceCounter(&mut c) };
    ((c as f64 / freq() as f64) * 1e9) as i64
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

pub fn devices() {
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

/// Starts recording: one thread per track.
pub fn start(desktop: Option<u32>, mic: Option<String>, dir: PathBuf, t0: i64, stop: Arc<AtomicBool>) -> Vec<JoinHandle<()>> {
    let mut threads = Vec::new();
    if let Some(pid) = desktop {
        let (d, s) = (dir.clone(), stop.clone());
        threads.push(thread::spawn(move || run(Source::Desktop(pid), "desktop", d, t0, s)));
    }
    if let Some(id) = mic {
        threads.push(thread::spawn(move || run(Source::Mic(id), "mic", dir, t0, stop)));
    }
    threads
}
