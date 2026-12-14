# Supamera

Supamera is a Kotlin camera app for Android 11 and newer. It uses Camera2, OpenGL ES 3, Android's video codecs and MediaStore. It has no ads, subscription, watermark or feedback button.

[Portrait](docs/main.png) · [Landscape](docs/wide.png) · [Minimalist](docs/minimal.png) · [Settings](docs/settings.png) · [Video format](docs/format.png) · [SVG logo](art/Supamera.svg)

These layout previews show the Life look with a synthetic landscape on the SHARK 9. The release opens the live camera. Version 1.0.3 uses Natural by default and preserves manually saved looks. Natural keeps the camera’s color balance when adjusting exposure. Both focus peaking and exposure stripes are monochrome. Supamera follows the phone's orientation even when system auto-rotate is off. Recording fixes the orientation at the moment you press REC.

## Quick start

1. Open Supamera. It starts in **Video** with the Natural look, 1080p output at the screen’s highest refresh rate for its current resolution (up to 240 fps), automatic codec selection and balanced compression.
2. Tap a subject to focus and meter. Hold to lock focus and exposure. Use the padlock to release. Pinch or drag the zoom rail.
3. Choose a film thumbnail. Try Food for a warm meal, Skin for portraits or Sunset for evening light. Tap the selected look or sliders to adjust the image. Save a custom profile for a recurring scene. For neutral color, select Natural and set AWB → Light source to Automatic. If you have edited Natural, tap its thumbnail again and choose **Reset look**.
4. Tap the rectangular **REC** button with the red dot in the bottom right. The same button becomes **STOP**. Pause and resume sit immediately to its left. The look is locked for the take. Keep Supamera in front while filming. Leaving capture stops the take.
5. The finished recording renders in the background. The gallery shows saved media and can retry interrupted renders. The temporary source is private and is removed after a successful save. Supamera writes one finished video directly to a hidden gallery entry, verifies it, then publishes it. Recording stops early if the estimated export would use up the remaining space. Keep room for the original and the finished file.
6. Choose **Photo** to take a full-resolution picture. The white shutter is in the same corner. Use the timer icon for delayed captures and three-photo bursts. The gallery can import selected files, apply a look, adjust color, center crop and trim clips. Edits save a copy.

## Set it up

- **Settings → Open in** selects Video, Photo or Last used. Minimalist mode hides the film strip and advanced shortcuts. Viewfinder controls and guides can be hidden individually.
- **Video & audio** sets the resolution, frame rate, priority, codec, stabilization, compression, audio and microphone. The summary shows the capture target and actual planned output separately. The app chooses an available format when a combination exceeds codec limits.
- **Reduce file size** lowers the target video bitrate by the selected percentage. A manual bitrate overrides the percentage. Turning reduction off uses a high bitrate. MP4 still uses a codec. Actual storage varies with the scene.
- **Files & folders** supports `YYYY`, `MM`, `DD`, `HH`, `mm`, `ss`, `{preset}`, `{fps}` and `{resolution}`. Try `DD.MM.YYYY_{preset}` and `#{n}` for duplicates. Photos and videos go to separate folders under `DCIM/Supamera`. Per-preset folders are optional.
- The manual row controls ISO, shutter, exposure, white balance and focus. Manual exposure locks ISO and shutter together. Return to Auto for changing light. The soft background effect keeps the center sharp and blurs the edges. It does not estimate subject depth.
- The default gold accent and six custom palette colors are available in Settings. [Halloween styling](https://raw.githubusercontent.com/nicitaacom/14_portfolio/refs/heads/production/dev_readme-ui-halloween.md) runs November 1–30. [Winter styling](https://raw.githubusercontent.com/nicitaacom/14_portfolio/refs/heads/production/dev_readme-ui-new-year.md) runs December 1–January 14. The app uses the local date without weather or location access. It caches the artwork for controls and hides the seasonal trim during recording and in the minimalist viewfinder. Decorations and guides stay out of saved media.
- Import standard 3D `.cube` files through Film adjustments. The supported size is 2–65 points per side with the standard 0–1 domain.

## Scene profiles and privacy

The sparkle icon opens keyword-based offline suggestions. The separate OpenAI option only sends the typed scene description with the profile instructions. It uses an API key supplied for that request, never stores the key in app preferences and does not upload camera media. The request uses the [Responses API](https://developers.openai.com/api/docs/quickstart) with [structured output](https://developers.openai.com/api/docs/guides/structured-outputs) and [GPT-5.4 nano](https://developers.openai.com/api/docs/models/gpt-5.4-nano). API charges can apply. Use offline suggestions to avoid network access. No key ships in the APK. For a distributed service, keep shared keys on a server following [OpenAI's key guidance](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety).

## SHARK 9 checks

The connected Blackview SHARK 9 reported Android 14. The app targets the main rear camera by default.

| Check | Result |
| --- | --- |
| Recording preview with frame-rate priority | In short Natural tests the viewfinder and camera both reached 30 fps at 1080p and 720p. The longest gap across REC was 51 ms at 1080p and 50 ms at 720p. |
| Live orientation | On-device tests forced all four Android display directions, including switching directly between landscape directions. The rear camera already applies a quarter turn to its preview texture. The app preserves its crop and applies orientation once. |
| Saved orientation | Four private rear camera test clips decoded to 1080 × 1920 in both portrait directions and 1920 × 1080 in both landscape directions, at 60 fps. Low scene contrast prevented direct content comparison. |
| Preview color chart | Four directions with mirroring both on and off preserved corner order, square proportions and neutral RGB values. The chart showed zero tinted guide pixels over neutral patches with both guides enabled. This test isolates rendering from sensor white balance. |
| Ordinary and advertised 120 fps rear sessions | Both returned about 30 distinct camera timestamps per second in short tests |
| Rear camera and microphone | A 1080p recording with one pause rendered 128 frames in 2.133 seconds. A two-pause recording rendered 191 frames in 3.183 seconds. Audio and video end times differed by 8.4 ms and 9 ms respectively. |
| Full-size portrait photo | 3072 × 4080 after applying the grade |
| Synthetic motion | Verified moving intermediate positions at 720p60, 720p120, 1080p120, 1440p60 and 2160p30 using H.265 |
| Background rendering | A synthetic export paused during a new 1080p take with the Food look. The viewfinder averaged 30 fps during recording and the export resumed and finished at 60 fps. A separate synthetic trimmed clip saved through MediaStore and appeared in the gallery. |
| Recovery | A deliberately interrupted synthetic export retried successfully, leaving one finished video and zero unfinished entries. Retrying after publication reused the saved video. |
| Camera lifecycle | Leaving during REC stopped the take. Returning, switching to photo and back, and rebuilding a failed viewfinder all passed. |
| Filenames | Five synthetic photos with the same base name verified counter suffixes, a custom prefix, and newest-first ordering. |
| UI | Verified the same lower-right REC and STOP bounds in portrait and landscape, plus REC placement in minimalist mode |

The phone advertises 120 fps in a special camera mode. On this model that mode reduced the viewfinder to 7.6 fps while recording only 30 fps. Both priorities now use a regular session on the SHARK 9. Supamera prepares the recording stream while the viewfinder starts, sends frames to it only after REC, and pauses background video processing during a new take. The renderer uses the real timestamps to estimate motion and create intermediate frames. Fast edges and occlusions may show artifacts. Upscaling cannot restore missing optical detail. The tested encoder tops out at 120 fps for 720p and 1080p, 60 fps for 1440p, and 30 fps for 4K. The 240 fps option requires an encoder that advertises support.

Export starts at the first picture and shifts both tracks together. On the SHARK 9 Supamera remembers each pause so it can remove extra gaps in video timestamps at resume. Uninterrupted takes and imported videos keep their original timeline. The timing tests measured track endpoints only. Long thermal runs, lip sync, other phones, every lens and the optional paid API have not been verified. RAW, HDR and optical controls depend on what each camera exposes.

## Build and update

Use JDK 21, the Android SDK with platform 36, Build Tools 36.1.0, and OpenSSL. Set `ANDROID_HOME` to that SDK. The Gradle wrapper is included.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
./build-release.sh
```

The debug app uses `com.nicitaacom.supamera.debug` so it can coexist with the installed release. The release script runs tests and lint, builds an optimized APK, signs it and verifies its signature and alignment. The result is `release/Supamera.apk` with its checksum in `release/Supamera.sha256`.

**Keep the private `.signing/` directory safe and back it up securely before removing the project.** The script generates a local signing identity on its first run. Android updates to this installation require that same identity. The signing files are ignored by Git. Never publish them.

The instrumentation tests in `app/src/androidTest` include a rear-camera and microphone test. Run that test only on an authorized phone. The camera test keeps its clips private and deletes them after inspection. The layout test uses a synthetic subject and the render tests generate their own patterns.
