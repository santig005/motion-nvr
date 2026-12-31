# Motion NVR

*[Leer en español](README.es.md)*

An old Android phone that works as a 24/7 motion-triggered video recorder for a cheap Wi-Fi camera, plus
an Android app to watch the clips. No subscription, no server: ffmpeg and bash in
[Termux](https://termux.dev/), Google Drive for storage, Kotlin and Jetpack Compose for the viewer.

![Twelve frames, one per second, of a clip cut by the recorder: five frames of empty scene, then a light block crossing it](docs/images/demo-clip.png)

*One clip cut by the real recorder, one frame per second. The scene is synthetic (no home footage is
published here). Motion is only looked for in the middle of the frame, so everything before t=23 is
footage from before the trigger. Reproduce it with [`demo/run-demo.sh`](demo/run-demo.sh).*

## Why it is harder than it looks

- **The seconds before the trigger matter most, and by then it is too late to start recording.** So it
  always records, and motion only decides what to keep.
- **The phone cannot decode 2K around the clock.** So it records one stream and watches another.
- **Cheap cameras fail in ways that look healthy.** They answer ping and accept connections while sending
  no video. "Is the process alive?" is the wrong question; "did it produce anything?" is the right one.
- **Nobody is there to restart it.** It has to recover from Wi-Fi drops, reboots, a hung camera, a full
  Drive and a router that hands out new addresses.

Those lessons were learned in production. [**docs/INCIDENTS.md**](docs/INCIDENTS.md) covers eleven real
failures with the wrong theories left in, and is the best thing to read here after this page.

## How it works

```mermaid
flowchart LR
  cam["Wi-Fi camera<br/>(RTSP)"]
  subgraph phone["Old phone, Termux"]
    seg["Segmenter<br/>copies, no re-encode"]
    ring[("Ring buffer<br/>last ~5 min")]
    det["Detector<br/>frame difference"]
    keep["Keeper<br/>cuts and trims clips"]
    sync["cloud-sync<br/>upload queue, retention"]
    dog["Watchdog"]
  end
  drive[("Google Drive")]
  app["Android app"]
  cam -->|"2K stream"| seg --> ring --> keep
  cam -->|"360p stream"| det -->|"motion windows"| keep
  ring -.->|"fallback if the<br/>360p stream dies"| det
  keep -->|"mp4 + jpg + metrics"| sync --> drive --> app
  cam -.->|"live view, direct"| app
  dog -.->|"restarts what stops<br/>producing"| seg & det & sync
```

- **Pre-roll from a ring buffer.** The 2K stream is copied to disk all the time, in short segments that
  are deleted after about five minutes unless motion claims them.
- **Detect on the sub-stream.** Motion is a frame difference over a cropped area of the 360p stream,
  about a fifth of the CPU of doing it on 2K (measured on the phone).
- **Clips end when the motion does.** Each clip is profiled on the 2K footage and cut 2.5 s after the last
  real movement. If the camera dropped out midway, you get two honest clips instead of one with a jump.
- **Atomic writes.** Clips and thumbnails are written as `.part` and renamed, so a half-written file is
  never uploaded. A first-finished, first-uploaded queue feeds Drive, with periodic scans as a safety net.
- **Self-healing.** The watchdog revives dead sessions and a blind detector, with backoff and a limit on
  attempts. If the 360p stream stays down, motion is searched for in the ring instead. A camera that
  changed address is found again by its RTSP credentials, and a hung one can be power-cycled through a
  smart plug. If the phone itself drops off Wi-Fi, it lights its own screen to make Android reconnect.
- **Detection on the viewing phone.** A small TFLite model labels each clip as person, vehicle, animal or
  none. It filters what is shown and announced, never what is recorded, and if the model is missing every
  alert goes through.

The reasoning behind each choice is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## The app

- Clips by day, with thumbnails, motion intensity, favorites, offline copies, and filters by camera or
  "people only"
- Live view straight from the cameras, as a grid when there are several
- A health screen: what was recording, detecting and uploading, and when it was not, from 1 hour to 30 days
- Alerts with a photo, optionally silent while you are at home, and separate ones when something breaks
- Home-screen widget; English and Spanish

## Try it without a camera

This runs the unmodified recorder against a synthetic RTSP camera on your computer. You need bash, ffmpeg
and [MediaMTX](https://github.com/bluenviron/mediamtx/releases) (tested with v1.23.0); it only listens on
`127.0.0.1`.

```bash
MEDIAMTX=/path/to/mediamtx bash demo/run-demo.sh 75     # Git Bash on Windows is slower: use 100
```

```
06:29:38 ▶ detector connected (ch1)
06:29:44 ✅ recording (fresh segments)
06:29:56 ►► motion (event open)
06:30:04 ■■ event closed (1798007396..1798007400); the keeper will preserve its segments
06:30:12 📊 mt_20261223_062952_demo.mp4 dur=12.000000s yavg_max=36.728 motion_frames=13 -> gallery
```

## Set it up for real

**Recorder**, on the phone, in Termux. [termux/README.md](termux/README.md) has the full steps, including
surviving reboots:

```bash
pkg install -y ffmpeg tmux openssh grep rclone python
git clone https://github.com/santig005/motion-nvr && cd motion-nvr/termux
cp cam.env.example ~/cam1.env      # edit it: your camera's RTSP address, user and password
cp *.sh camera-locate.py wifi-nudge.jar ~/ && chmod +x ~/*.sh
termux-setup-storage
rclone config                      # create a Google Drive remote called "gdrive"
~/boot-start-cam.sh                # starts the watchdog, which starts everything else
```

**App.** Open [`consumer-app/`](consumer-app/) in Android Studio. It needs your own Google OAuth client;
the steps are in [consumer-app/README.md](consumer-app/README.md).

**Frigate** (optional). [`frigate/`](frigate/) has a starting config, in case you have an always-on
computer and want real-time object detection.

## Tests

```bash
bash termux/tests/run-tests.sh          # clip boundaries, wedge handling, health accounting
bash termux/tests/test-watchdog.sh      # recovery ladder
bash termux/tests/test-cloud-sync.sh    # upload queue and logs
python3 termux/tests/test-camera-locate.py
python3 termux/tests/test-camera-power.py
python3 termux/tests/test-phone-power.py
bash termux/tests/mutation-check.sh     # puts 51 fixed bugs back, one by one; the tests must catch each
```

They need no camera, phone or network: 327 checks in all. [CI](.github/workflows/ci.yml) runs them on
every push, along with the demo above, the app build and 65 JVM tests.

## Limitations

- The recorder has to be on the camera's network, and the phone should stay plugged in.
- Motion means changed pixels. Shadows, insects and rain also make clips; the on-device labels hide that
  noise but do not remove it, and their accuracy has not been measured.
- Alerts for new clips come from a poll every 15 minutes or so, not from a push.
- An entry-level phone handles about two cameras.
- Built and used with one camera model (FAMVIVA, on the AJCloud platform). It should work with any camera
  that offers a main and a secondary RTSP stream, but only that one has been tried.
- The app asks for read access to the whole Drive, because the clips are uploaded by another program.

## Repository

```
termux/         the recorder: bash, ffmpeg and a few Python helpers, with their tests
consumer-app/   the Android app (Kotlin, Compose, Media3)
demo/           the recorder against a synthetic camera
docs/           architecture, incidents, roadmap and design plans
frigate/        optional Frigate configuration
```

## License

[MIT](LICENSE)
