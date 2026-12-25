# Image quality: not MAX but ULTRA

The goal is a picture like a DSLR, with the Canon 5D Mark IV as the direction. Quality is more than
pixels. It is light, noise, sharpness, focus, color and steady motion. So Supamera combines the
camera, the graphics processor and AI models that run on the phone.

## The gap to a 5D Mark IV

A large sensor collects more light in the same time. More light means less noise.

| Camera | Sensor | Aperture | Light compared with a 5D Mark IV at f/4 |
| --- | --- | --- | --- |
| Canon 5D Mark IV | 36 × 24 mm | f/4 zoom | 1 |
| SHARK 9 rear | 5.2 × 3.9 mm | f/1.8 | about 1/9 |
| SHARK 9 front | 3.7 × 2.7 mm | f/2.0 | about 1/22 |

These are calculated from the sizes the phone reports, at the same shutter speed. Nine merged
exposures give the rear camera about the same light, as long as the scene holds still.
Moving subjects, the blurred background of a large lens and optical zoom stay ahead on the 5D.

## Light first

![A phone inside a ring light on a stand](../art/ring-light.svg)

Twice the light on the subject helps as much as merging two exposures, and it also works for
moving subjects. Try a window or a lamp in front of you, then a ring light on a stand.
**Video format** shows the same tip.

## What Supamera uses

| Layer | What it does | Code |
| --- | --- | --- |
| Camera2: 4K or 1440p video | Films more pixels than the video keeps. Shrinking averages them | `choosePlan` in `Core.kt` |
| Camera2: burst | Four, six or nine exposures in the dark | `CameraEngine.take` |
| Camera2: RAW10 sensor data | The same burst before the phone smears it. Tested with both main SHARK 9 cameras | `photo/SensorReader.kt` |
| OpenGL ES 3 in 16 bits | Merges sensor pixels into a photo, with colors learned from a normal one | `photo/SensorDeveloper.kt` |
| Camera2: best noise mode, manual ISO, shutter and focus | The cleanest single exposure | `CameraEngine.request` |
| OpenGL ES 3 in 10 bits | Lines up and merges photo exposures and video frames | `photo/LinedUpBlend.kt` |
| OpenGL ES 3 at five sizes | Removes blotches and keeps edges | `photo/SpeckFilter.kt` |
| Kotlin motion tracking | Follows the camera to a fraction of a pixel | `CameraMotion.kt` |
| Kotlin steady path | Removes the shake of walking | `SteadyPath.kt` |
| MediaCodec H.265 | Smaller files at the same quality | `Movie.kt` |
| AI: Google ML Kit | Recognizes the scene and picks a look | `SceneEye.kt` |
| AI: Image-Adaptive-3DLUT | Corrects light, contrast and color | `ColorModel.kt` |
| AI: OpenAI, optional | Turns a typed description into a look. Uses your own key | `Profiles.kt` |

The first two AI models are inside the APK and work offline. OpenAI receives only the typed text,
never a photo or video.

## OpenAI for video

OpenAI [shut down its video API](https://developers.openai.com/api/docs/guides/video-generation.md)
on September 24, 2026, without a direct replacement. Its guide describes making and editing videos
from a description, not removing noise or upscaling. So video enhancement runs on the phone.

An AI that redraws a picture can also invent faces and letters. Supamera keeps what the camera saw.

## Next steps, by expected effect

1. Compare back camera photos of a real, dim scene again. Version 1.0.16 removed false sharpness, which
   so far was only checked with an artificial scene. **Smaller photos** also hides most of the gain,
   because it halves the back camera's picture.
2. Merge exposures of different brightness for windows and lamps.
3. Save photos faster. Developing sensor data takes 5 to 8 seconds in a test build.
4. Try an on-phone AI model for noise and small text. Keep it only if it beats the current merge.

Every step needs a number before and after. Add it to [the version list](../CHANGELOG.md).
