# Supamera

Take photos and record video with live film looks, manual controls, and an uncluttered minimalist mode. Edit a copy in the gallery or enhance a photo offline. No ads, subscription, or watermark.

**[Download Supamera.apk](https://github.com/nicitaacom/Supamera/releases/latest/download/Supamera.apk)** · [Latest release](https://github.com/nicitaacom/Supamera/releases/latest) · [SHA-256 checksum](https://github.com/nicitaacom/Supamera/releases/latest/download/Supamera.sha256)

Requires **Android 11 (API 30) or newer**, a camera, and **OpenGL ES 3.0**. A microphone is optional.

<p align="center">
  <a href="docs/main.png"><img src="docs/main.png" width="31%" alt="Video mode with the Natural look, winter trim, and the red REC button"></a>
  <a href="docs/photo-standard.png"><img src="docs/photo-standard.png" width="31%" alt="Photo mode with the Sunset look, manual exposure controls, and the white SHOOT button"></a>
  <a href="docs/minimal.png"><img src="docs/minimal.png" width="31%" alt="Minimalist viewfinder with the film strip and manual controls hidden"></a>
</p>

**Video · Photo · Minimalist** on a Blackview SHARK 9 with a synthetic landscape. Tap an image to see the controls at full size.

<details>
<summary>More previews, including landscape views and seasonal themes</summary>

- **Camera** · [Standard](docs/standard.png) · [Landscape](docs/wide.png) · [Frontal](docs/frontal.png) · [Frontal landscape](docs/frontal-wide.png) · [Night](docs/night.png)
- **Capture** · [Photo](docs/photo.png) · [Photo landscape](docs/photo-wide.png) · [Recording](docs/stop-portrait.png) · [Recording landscape](docs/stop.png)
- **Controls** · [Settings](docs/settings.png) · [Video format](docs/format.png) · [Timer](docs/timer.png) · [Timestamp](docs/timestamp.png)
- **Themes** · [Winter](docs/stamped.png) · [Winter landscape](docs/stamp-wide.png) · [Halloween](docs/halloween.png) · [Halloween landscape](docs/halloween-wide.png) · [Halloween settings](docs/halloween-sheet.png) · [SVG logo](art/Supamera.svg)

</details>

## Features

- **🎟️ Custom timestamp:** your date pattern, color, size and 1 of five fonts, shown on your photos and videos.
- **🏷️ Custom filename:** build it from `YYYY`, `MM`, `DD`, `HH`, `mm`, `ss`, `{preset}`, `{fps}` and `{resolution}`.
- **🚀 Ultra from your hardware, not just max:** it films at the lens's largest video size and shrinks it for sharper text, merges four to nine shots in the dark, and adds frames between the camera's own.
- **🎨 Filters:** 17 film looks with manual controls, plus your own `.cube` files.
- **🎬 4K and 120 fps:** both go as far as your phone's video encoder can. A SHARK 9 does 4K at 30 fps and 1080p at up to 240 fps. Frames beyond what the camera films are made in between.
- **✨ AI enhance:** corrects light, color and grain on the phone, with no network.
- **🎥 Video stabilization:** choose Walking or Light, applied after you tap STOP.
- **⚡ Performance optimized:** the GPU does the image work, and rendering in the background slows down to keep the viewfinder smooth.
- **💎 Nice UI:** a minimalist viewfinder, seven accent colors and seasonal styling.
- **🪶 Lightweight:** one APK of about 23 MB, AI models included.
- **🆓 Free:** no ads, subscription or watermark.

## Install on Android

<picture>
  <source media="(max-width: 560px)" srcset="docs/install-android-mobile.svg">
  <img src="docs/install-android.svg" alt="Download Supamera.apk, open it from Downloads, allow the browser or file manager to install it if prompted, then tap Install, Open, and allow camera access.">
</picture>

1. On your phone, [download Supamera.apk](https://github.com/nicitaacom/Supamera/releases/latest/download/Supamera.apk). The APK is the only file you need.
2. Tap the completed download in your browser or open **Supamera.apk** from **Downloads**.
3. If Android asks, tap **Settings** and turn on **Allow from this source** for the browser or file manager you used. Go back to the installer. You can [turn that permission off](https://support.google.com/pixelphone/answer/7391672?hl=en) afterward.
4. Tap **Install**, then **Open**. Allow camera access. Allow the microphone for sound, or choose **Record without audio** when recording.

Already installed? Open the latest APK and tap **Update** to keep your settings. If Android rejects an update, check that your copy came from this repository and that the version is newer. A build signed with a different key cannot update the app in place.

## Automatic updates

Open **Settings → Updates** for two options.

- **Auto-update over Wi-Fi** is on by default. When you open Supamera on Wi-Fi, it checks the [latest public GitHub release](https://github.com/nicitaacom/Supamera/releases/latest) at most once every 24 hours. It downloads newer versions automatically. If you've started using the camera or an export is running, installation waits for another opening. Turn the switch off to skip automatic checks.
- **Check for updates** works at any time, even with the switch off. It uses your current internet connection. If a newer version is available, review its size and tap **Download and install** or **Later**. A manual check leaves your automatic update setting and schedule unchanged.

The check sends no photos, video, or account details. Before installing, Supamera verifies the APK's SHA-256, package name, version, and signing certificate.

The first time an update is ready, tap **Open settings** if prompted and enable **Allow from this source** for **Supamera** itself. This is separate from the browser permission. Return to the app to continue. [Android 12 and newer can install self-updates automatically](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int)). Android 11 and some other devices ask you to confirm. Reopen Supamera if Android closes it during installation.

<details>
<summary>See both update controls and an example permission request</summary>

![Auto-update over Wi-Fi starts on. The Check for updates button stays available after switching it off. Choose Open settings to allow installation or Later to postpone.](docs/updates.svg)

</details>

## Quick start

Supamera opens the live camera with the Natural look by default and remembers saved looks. Natural keeps the camera’s color balance when adjusting exposure. The viewfinder follows the phone’s orientation even when system auto-rotate is off. Recording fixes the orientation at the moment you press REC.

1. Open Supamera. It starts in **Video** with the Natural look, 1080p output at the screen’s highest refresh rate for its current resolution (up to 240 fps), automatic codec selection and balanced compression.
2. Before capture, tap **Frontal** to switch cameras or hold it to choose a lens. The front camera uses your accent color. In Video, you can also double-tap the live picture to switch cameras before or during a recording. Tap a subject once to focus and meter. Hold on the subject to lock focus and exposure. Use the padlock to release. Pinch or drag the zoom rail.
3. Scroll the thumbnails horizontally in portrait or vertically in landscape. The look nearest the center applies immediately and stays selected for capture. You can also tap a thumbnail. Try Food for a warm meal, Skin for portraits or Sunset for evening light. Tap the active look to adjust it or save a profile. For neutral color, select Natural and set AWB → Light source to Automatic. To undo edits to Natural, tap its thumbnail again and choose **Reset look**.
4. Tap **REC** in the bottom right. While the timer runs, **double-tap Frontal beside Pause** to switch cameras. Double-tap again to return. A single tap on that button leaves the camera unchanged. The picture briefly holds while the other camera opens. Audio, the recording timer and the selected look continue in one video. Tap **STOP** to finish. Leaving capture stops the take.
5. The finished recording renders in the background. Each new take queues its own export. Supamera checks for interrupted jobs on startup. You can also use **Gallery → Retry rendering**. The temporary source is private and is removed after a successful save. Supamera writes one finished video directly to a hidden gallery entry, verifies it, then publishes it. Recording stops early if the estimated export would use up the remaining space. Keep room for the original and the finished file.
6. Choose **Photo** and tap **SHOOT**. The [white button](docs/photo-standard.png) has a dark [circle-plus icon](art/shoot.svg) and sits in the same bottom-right corner as REC. It springs back as you lift your finger. A quick iris animation marks each exposure in the viewfinder, including timer shots and each photo in a three-photo burst. Use the timer icon to set those options. The [New Year theme](docs/photo.png) adds snowflakes and a snowy edge. The gallery can import selected files, apply a look, adjust color, center crop and trim clips. Edits save a copy.

## Gallery

When the gallery is empty, a [photo and film illustration](art/empty-gallery.svg) appears above **No images or videos**. You can still import a file or open **Trash** to restore one.

Tap the right edge of the viewer for the next photo or the left edge for the previous one. Taps switch instantly. Drag right or left and the photos follow your finger. A short drag springs back. Drag about a fifth of the way across the screen to switch photos before you lift your finger. Browsing follows the grid order, skips videos and stops at the first and last photos.

The photo viewer keeps the screen orientation you opened it in. You can tap the same spot to browse photos of different shapes. Rotation returns to normal when you close the viewer or switch to a video.

Spread two fingers to zoom in up to 6×. While zoomed in, drag with one finger to look around. Pinch back to fit the whole photo and resume browsing. Double-tap away from the edges to zoom in, then double-tap again to reset. Switching between **Original** and **Enhanced** keeps the same area in view.

Open a photo and tap **AI Enhance**. Switch between **Original** and **Enhanced** to compare them, then choose **Save copy** with Enhanced selected. The copy is a JPEG in the original Supamera folder, or in `Photos` when **Subfolders by preset** is off. **Import photo or video** also supports enhancement for photos. Imported photos use the configured photo naming template and the Enhanced preset folder if folders are enabled. The original stays unchanged. As with other gallery edits, large inputs are scaled to fit 18 megapixels and 5,000 pixels on the longest side.

The app estimates scene brightness and grain. A small neural network on the phone’s GPU uses neighboring pixels to reduce noise and preserve edges. The color model from [AI camera](#ai-camera-and-privacy) then corrects light, contrast and color. The noise model ships with Supamera and runs offline without an API key, network requests or downloads. It was [trained on synthetic examples](tools/train_enhance.py). It can soften fine textures or change intentional film grain. Compare the result before saving.

Open a Supamera photo or video and tap **Delete → Move to Trash**. To skip the prompt, turn on **Settings → Gallery → Skip delete confirmation**. This is off by default. The viewer stays open on the next photo, or the previous photo if you reached the end. When no photos remain, it opens a video. Moving the last item to Trash returns you to the empty gallery.

To undo, open **Gallery → Trash**, select the item and tap **Restore**. Supamera displays the expiration date when [Android provides one](https://developer.android.com/reference/android/provider/MediaStore.MediaColumns#DATE_EXPIRES). Android manages removal after expiration. Only the selected file moves. Imported originals are read-only.

## Night

Scroll past **City** to the [Night thumbnail with a crescent moon](docs/night.png). The look applies to the live viewfinder, JPEG photos and rendered video. It brightens shadows while keeping deep blacks and protecting the colors of bright signs. It uses automatic ISO and shutter speed and adds no film grain. If you already have a profile named Night, the built-in look appears as **Night (app)**.

Tap the selected thumbnail to change **Intensity**, **Lift shadows** and **Protect highlights**. Start with **Settings → Image → Noise reduction → Fast**. If the camera supports **High quality**, try it for extra smoothing in dark scenes. **Off** disables noise reduction.

Night uses a gentler brightness curve where light fades into shadow. It reduces color speckles over a wider area than brightness noise to keep edges clear. The high-refresh preview and video renderer also reuse part of the last exposure where brightness and color remain steady. Large changes immediately use the current frame. The renderer cleans each exposure before creating intermediate frames. Photos use a single exposure.

## Frame rate and preview

**Video format → Frame rate → Auto** reads the screen’s supported modes. A 90 Hz display starts with a 90 fps target and a 240 Hz display starts with a 240 fps target. A manual selection takes precedence until you choose Auto again. A note under the setting names the screen's limit, when a faster PC monitor helps, and how many frames the camera films itself. Check **Capture target** and **Saved video** for the sensor rate and the output the phone can produce together with the selected resolution and codec.

The camera uses a fast repeating request in both modes. A full-size photo can still use a longer exposure. The viewfinder starts estimating camera movement when each exposure arrives. It measures the original brightness before grain or VHS effects. The GPU shifts the whole image together between exposures to keep straight edges from bending. Independently moving subjects can still show ghosting. The app requests the faster screen mode only while visible. Android can reduce the rate for power or temperature.

If the viewfinder falls behind the display, background rendering slows down to leave time for preview frames. Export speed recovers as the viewfinder catches up or the camera closes. Starting a recording pauses background rendering until the recording ends. These adjustments affect how long saving takes. The finished clip keeps its selected frame rate and duration.

The video renderer works from the original camera timestamps. It creates intermediate images when the output rate is higher and samples fewer images when the output rate is lower. The video keeps its normal speed and audio timing. A 90 Hz screen can only show up to 90 updates per second at normal speed. Use slower playback to inspect 120 or 240 fps output. These frames estimate motion between exposures, so they cannot reveal detail the sensor missed.

Each intermediate image shifts one real exposure as a whole, following the camera's pan, roll and zoom. Text and straight edges keep their shape. Subjects moving on their own keep the camera's frame rate. If no single camera movement explains the change between two exposures, the export repeats the nearer exposure.

**Settings → Video & audio → Stabilization** starts on **Walking**. After you tap STOP, Supamera reads the whole recording, finds how the camera moved and renders along a smooth path. It shifts and turns the picture, so a shaky clip loses up to 20% of its edges. A still shot keeps the whole picture. **Light** crops up to 10%. **Off** keeps every edge and renders faster. Blur from a hard step stays in the recording, so bright light gives the cleanest result.

## Timestamp and guides

Tap **Stamp** above the bottom-right capture button, or open **Settings → Timestamp**. Stamping starts off. Enable **Stamp photos and videos** and choose a swatch or a six-digit hex color, a date pattern, one of five fonts, and a size from 16 to 84 px at 1080p. Size scales with the short edge of the picture. The viewfinder moves the preview above controls. The final stamp sits in the lower-right corner of the JPEG or video. RAW files stay untouched.

Try `DD.MM.YYYY HH:mm:ss`, `YYYY-MM-DD` or `DD MMM YY hh:mm AP`. Each take keeps its capture time, time zone and style even if you change the settings before rendering finishes. The clock advances during recording and skips the time spent paused.

Focus peaking appears only while the Focus panel is open. Exposure stripes appear only in the ISO, Shutter and Exposure panels. These guides are optional. Noise reduction also smooths low-contrast patches in the shadows, with less smoothing across bright edges.

## Set it up

- **Settings → Open in** selects Video, Photo or Last used. Minimalist mode hides the film strip and advanced shortcuts. Viewfinder controls and guides can be hidden individually.
- **Video & audio** sets the resolution, frame rate, priority, codec, stabilization, compression, audio and microphone. Supamera films with the largest video size the lens offers at that rate, then shrinks the picture to your resolution, which keeps small text sharper. The summary shows the capture target and actual planned output separately. The app chooses an available format when a combination exceeds codec limits.
- **Photo quality → Smaller photos** starts on and fits each new photo within 1,920 pixels on the long side. Turn it off to keep every pixel of the lens. RAW files keep their full size.
- **Reduce file size** starts on. It lowers the target video bitrate by the selected percentage. A manual bitrate overrides the percentage. Turning reduction off uses a high bitrate. MP4 still uses a codec. Actual storage varies with the scene.
- **Files & folders** supports `YYYY`, `MM`, `DD`, `HH`, `mm`, `ss`, `{preset}`, `{fps}` and `{resolution}`. Try `DD.MM.YYYY_{preset}` and `#{n}` for duplicates. Photos and videos go to separate folders under `DCIM/Supamera`. Turn off **Subfolders by preset** to save new files straight into `Photos` and `Videos`. Existing files stay where they are.
- The manual row controls ISO, shutter, exposure, white balance and focus. Manual exposure locks ISO and shutter together. Return to Auto for changing light. The soft background effect keeps the center sharp and blurs the edges. It does not estimate subject depth.
- The default gold accent and six custom palette colors are available in Settings. [Halloween styling](https://raw.githubusercontent.com/nicitaacom/14_portfolio/refs/heads/production/dev_readme-ui-halloween.md) runs November 1–30. [Winter styling](https://raw.githubusercontent.com/nicitaacom/14_portfolio/refs/heads/production/dev_readme-ui-new-year.md) runs December 1–January 14. The app uses the local date without weather or location access. It caches the artwork for controls and hides the seasonal trim during recording and in the minimalist viewfinder. Decorations and guides stay out of saved media.
- Import standard 3D `.cube` files through Film adjustments. The supported size is 2–65 points per side with the standard 0–1 domain.

## AI camera and privacy

[How Supamera gets the most out of a phone camera](docs/image-quality.md) · [Versions and possible regressions](CHANGELOG.md)

Tap the sparkle icon, or open **Settings → AI camera**. Both switches start on and run on the phone without a network connection. Supamera never uploads photos or videos.

- **Pick the look for me** recognizes the scene each time you tap SHOOT or REC with Natural selected. It adds a gentle Food, Skin, Sunset, City, Life or Night look and shows its name. Documents and unclear scenes stay Natural. Any other film you select stays your choice. A video uses the scene from the moment you tap REC.
- **Enhance photos and videos** corrects light, contrast and color in every new capture except Night, which has its own treatment. Photos are also cleaned of grain and blotches, including Night. In the dark, SHOOT takes four to nine exposures and merges them, so hold the phone still until the message changes. It uses data straight from the sensor if the lens offers it, plus one normal photo for the colors. Anything that moves comes from the first exposure alone. Flash, RAW and burst photos use a single exposure. In videos, each frame is averaged with the clean frames before it. A video uses one color correction from start to finish, so its colors stay steady. The unenhanced version is not kept. Turn the switch off to save captures with their look alone.

A [published color model](https://github.com/HuiZeng/Image-Adaptive-3DLUT) (Apache-2.0, trained on the research-licensed MIT-Adobe FiveK photos) chooses the correction. It maps colors and never redraws faces or text. [Google ML Kit](https://developers.google.com/ml-kit/vision/image-labeling) recognizes scenes with a model inside the APK. Supamera removes the services ML Kit uses to send usage statistics.

**Describe a scene** offers keyword-based offline suggestions. The separate OpenAI option only sends the typed scene description with the profile instructions. It uses an API key supplied for that request, never stores the key in app preferences and does not upload camera media. The request uses the [Responses API](https://developers.openai.com/api/docs/quickstart) with [structured output](https://developers.openai.com/api/docs/guides/structured-outputs) and [GPT-5.4 nano](https://developers.openai.com/api/docs/models/gpt-5.4-nano). API charges can apply. Use offline suggestions to avoid network access. No key ships in the APK. For a distributed service, keep shared keys on a server following [OpenAI's key guidance](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety).

## SHARK 9 checks

<details>
<summary>View camera, export, and gallery test results on Android 14</summary>

The connected Blackview SHARK 9 reported Android 14. The app targets the main rear camera by default.

| Check | Result |
| --- | --- |
| AI Enhance | On a synthetic gray patch, average brightness rose from 60.05 to 84.04 and noise fell from 9.56 to 3.84 levels out of 255. Tests covered one-pixel lines, tile boundaries and color edges. The 3072 × 4080 filter pass took 272–300 ms in short runs, excluding file decoding and saving. The viewfinder averaged 84.5 updates/s after closing the comparison. |
| Gallery actions | The saved 2112 × 2112 enhanced copy retained its source dimensions and folder. The original remained byte-for-byte identical. Moving a synthetic photo and video to Trash and restoring them also preserved their bytes. Tests checked canceling Delete, refreshing both grids and hiding Delete for imports. |
| Night look | On the dim side of a synthetic lamp, brightness noise measured 9.43 levels in Night 1.0.8, 7.05 in City, 4.14 in Night with Fast noise reduction and 3.56 in Night with High quality. The test measures variation down columns of equal brightness on a 0–255 scale. A separate gray patch averaged 34.0 with Natural and 50.9 with Night. |
| Night video | In two 60 fps exports from the same noisy lamp clip, frame-to-frame brightness variation fell from 2.41 with City to 1.36 with Night. The test measured changes in the green channel between original exposure times and checked for trails behind a moving light. |
| Photo and video preview | In short tests on the 90 Hz screen, the interpolated preview averaged 87.7 updates/s with City and 89.3 with Night in both Photo and Video. The camera supplied 30 exposures/s. |
| Recording | The preview averaged 84.0 updates/s with Food and 87.8 with Night while recording. In both tests the longest preview gap was 23 ms and the longest gap between camera frames was 34 ms. |
| Focus and exposure lock | The SHARK 9 extended a 30 ms exposure to 90 ms when locked in low light. Holding the metered shutter and ISO on the manual-capable rear lens kept the sensor at 30 fps. With no export active, locked preview averaged 85.9 updates/s in Photo, 83.8 in Video and 82.9 during recording. |
| Camera switching | Android touchscreen tests covered Frontal, double-taps on the picture before and during recording, single-tap focus and stopping during a switch. One rear to front to rear take held the picture for 393 ms and 524 ms. The rendered video contained 437 frames at 90 fps. The audio and video tracks ended 2.6 ms apart. |
| Panning past a light | In a synthetic 640 × 360 pan, the largest sideways bend of a vertical light fell from 6.89 to 0.09 pixels with Vision 250D, 7.19 to 0.10 with Vision 500T and 7.82 to 1.00 with VHS '89. VHS keeps its intentional tape jitter. |
| Bright edges and noise | A synthetic blue scene with a white strip had zero black edge pixels. Dark-patch noise fell from 6.15 to 3.54 levels. A white plate test found zero pixels more than two levels brighter than the plate in the preview and upscaled image. |
| Stamp | Decoded JPEG and four rotated 60 fps videos matched the upright bottom-right text. Tests covered a midnight rollover, pause and restored render job. A private 1080p take yielded 276 frames at 90 fps with a 13.1 ms difference between track ends. |
| Live orientation | On-device tests forced all four Android display directions, including switching directly between landscape directions. The rear camera already applies a quarter turn to its preview texture. The app preserves its crop and applies orientation once. |
| Saved orientation | Four private rear camera test clips decoded to 1080 × 1920 in both portrait directions and 1920 × 1080 in both landscape directions, at 60 fps. Low scene contrast prevented direct content comparison. |
| Preview color chart | Four directions with mirroring both on and off preserved corner order, square proportions and neutral RGB values. The chart showed zero tinted guide pixels over neutral patches with both guides enabled. This test isolates rendering from sensor white balance. |
| Ordinary and advertised 120 fps rear sessions | Both returned about 30 distinct camera timestamps per second in short tests |
| Rear camera and microphone | A 1080p recording with one pause rendered 128 frames in 2.133 seconds. A two-pause recording rendered 191 frames in 3.183 seconds. The one-pause test had a 12.9 ms difference between track ends on the latest run. |
| Full-size portrait photo | 3072 × 4080 after applying the grade |
| Synthetic motion | A moving shape at 30 fps produced 24, 30, 90, 120 and 240 fps exports. At 240 fps, the first source interval had seven distinct intermediate positions. Checked H.264 and H.265 at 720p240 and 1080p240, plus H.265 at 1440p60 and 2160p30. |
| Background rendering | While a four-second 1080p clip exported, the Food preview averaged 84.0 updates/s with a 60 fps export target. The Night preview averaged 83.4–86.0 updates/s with a 90 fps target. Both exports paused during recording and resumed to finish all 240 and 360 frames respectively. |
| Pause and resume | The STOP control stayed attached while Pause changed to Resume and back. The preview averaged 85.9 updates/s during the test take. The final clip contained 213 frames at 90 fps and the tracks ended 9.5 ms apart. |
| Recovery | A deliberately interrupted synthetic export retried successfully, leaving one finished video and zero unfinished entries. Retrying after publication reused the saved video. |
| Camera lifecycle | Leaving during REC stopped the take. Returning, switching to photo and back, and rebuilding a failed viewfinder all passed. |
| Filenames | Five synthetic photos with the same base name verified counter suffixes, a custom prefix, and newest-first ordering. |
| UI | Verified lower-right REC, STOP and SHOOT placement, Frontal with all seven accents, the landscape menu dividers and look selection during drags in both orientations. The layout tests use a synthetic background. |

The phone advertises 120 fps in a special camera mode. On this model that mode reduced the viewfinder to 7.6 fps while recording only 30 fps. Both priorities now use a regular session on the SHARK 9. Supamera prepares the recording stream while the viewfinder starts, sends frames to it only after REC, and pauses background video processing during a new take. The renderer uses the real timestamps to estimate motion and create intermediate frames. Subjects moving on their own keep the camera's frame rate. Upscaling cannot restore missing optical detail. The SHARK 9 advertises 120 fps encoding at 720p and 1080p. An offline rendering test confirmed that both codecs could also save 240 frames in a one-second file at those resolutions. Playback may drop frames. Higher resolution options on this device are limited to 60 fps at 1440p and 30 fps at 4K.

Export starts at the first picture and shifts both tracks together. On the SHARK 9 Supamera remembers each pause so it can remove extra gaps in video timestamps at resume. Uninterrupted takes and imported videos keep their original timeline. The timing tests measured track endpoints only. Long thermal runs, lip sync, other phones, every lens and the optional paid API have not been verified. RAW, HDR and optical controls depend on what each camera exposes.

</details>

## Build from source

Supamera uses Kotlin, Camera2, OpenGL ES 3, Android's video codecs, and MediaStore.

Use JDK 21, the Android SDK with platform 36, and Build Tools 36.1.0. Set `ANDROID_HOME` to that SDK. The Gradle wrapper is included.

```sh
./gradlew testDebugUnitTest \
  lintDebug assembleDebug
./build-release.sh
```

The debug app uses `com.nicitaacom.supamera.debug` so it can coexist with the installed release. The release script runs tests and lint, builds an optimized APK, signs it and verifies its signature and alignment. The result is `release/Supamera.apk` with its checksum in `release/Supamera.sha256`.

**Back up the signing key and never publish it.** The script uses Android's `~/.config/.android/debug.keystore`, or the file named in `SUPAMERA_KEY`, and stops if it is missing. Android updates require that same key. The key used up to 1.0.12 is lost, so uninstall such a copy before you install 1.0.17 or newer. Your saved photos and videos stay on the phone.

The instrumentation tests in `app/src/androidTest` include camera and microphone tests. Run them only on an authorized phone. `SwitchLensTest` uses both cameras. The camera tests keep their clips private and delete them after inspection. The layout test uses a synthetic subject and the render tests generate their own patterns.

### Publish a GitHub release

Maintainers need Python 3, the [GitHub CLI](https://cli.github.com/) signed in with write access, and the signing key. Keep the key off GitHub.

1. Increase both `versionCode` and `versionName` in [app/build.gradle](app/build.gradle). Use a stable version such as `1.0.13`.
2. Commit and push the release to `production`. Run `./publish-release.sh` from that clean checkout.
3. Follow [Publish signed APK](https://github.com/nicitaacom/Supamera/actions/workflows/publish.yml). The command builds and signs locally, uploads only `Supamera.apk` and `Supamera.sha256` to a draft, and starts the workflow. Actions tests the same commit, rebuilds the unsigned app, compares the APK contents, and verifies the signer and checksums before publishing the version tag.

If verification fails, the draft stays unpublished. Inspect the failed step before retrying. To check a public download, save both assets in one folder and run `sha256sum --check Supamera.sha256` there.
