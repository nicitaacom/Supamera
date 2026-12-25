# Versions

What each version improved, and what to check if something got worse.
Newest first. Every line comes from the commit history.

## How to find a regression

1. Note the version. Hold the Supamera icon on the phone and open its info page.
2. Find the version below and read **Could get worse**.
3. Turn off the setting named there and capture the same scene again.
4. Still bad? Compare with the older version. `git log v1.0.12..v1.0.13` lists every change between two tags.

## 1.0.18 · 2026-12-25

- **Short shakes in videos:** a frame smeared by a shake, such as the tap on stop, takes its detail from the sharp frame before it. Text no longer dissolves like water.
- **Could get worse:** rendering takes longer if only **Steady** is on, because it now cleans the video too. Fine text may shift by a pixel during a shake.

## 1.0.17 · 2026-12-25

- **One Supamera:** back to the package `com.nicitaacom.supamera`. The separate `next` build is gone.
- **Could get worse:** settings start from their defaults, because it is a fresh installation with a new key.

## 1.0.16 · 2026-12-25

- **One Supamera:** the new package has the same name. It replaces the first one, whose signing key is lost.
- **Back camera, dark photos:** no longer sharpened too much. Artificial text at the back camera's scale: contrast 1.22 → 1.04, where 1.00 is exact.
- **Could get worse:** dark photos from the back camera look softer than in 1.0.15. That sharpness was partly false.

## 1.0.15 · 2026-12-25

| Improved | How | Measured on a SHARK 9 |
| --- | --- | --- |
| Detail in dark photos | Merges up to nine pictures straight from the sensor. Colors come from one normal photo | Fine contrast, older merge → now. Front camera, dark desk: 1.80 → 3.04. Rear camera, another scene: 2.27 → 2.39 |
| Specks in photos | One or two stray pixels in a calm area take the color around them | Artificial dark photo, six exposures: noise 0.65 → 0.63 |
| **Frame rate** | Explains the screen's limit, when a higher rate helps on a PC monitor, and how many frames the camera films itself | |

**Could get worse**

| What you may see | Why | Setting to try |
| --- | --- | --- |
| A little more fine grain in dark photos | More detail is kept. Dark desk: noise 0.65, the older merge 0.22, the phone's own photo 1.80 | AI camera → **Enhance photos and videos** off |
| Dark photos take up to 0.6 s longer to capture | The normal photo waits for the sensor pictures. Rear camera: 1.7 → 2.3 s | The same |
| Wrong colors on something that moved | Colors come from a photo taken just after the sensor pictures | The same |

If a lens does not deliver sensor data, or the result does not match the normal photo, Supamera uses the older merge.

## 1.0.14 · 2026-12-25

- **Video format** starts with a tip and a picture: good light helps more than any setting.
- **Could get worse:** you scroll further to reach the settings on that screen.

## 1.0.13 · 2026-12-25

| Improved | How | Measured on a SHARK 9 |
| --- | --- | --- |
| Small text in videos | Films in 4K with the rear camera and 1440p with the front one, then shrinks to 1080p | 27 exposures/s in 4K, the same as 1080p before |
| Noise in videos | Each frame is averaged with the clean frames before it | Artificial pan: noise 2.23 → 1.29, small text changed by 4% |
| Noise in dark photos | Up to nine exposures are lined up and merged, then filtered | Artificial dark photo, six exposures: noise 2.19 → 0.65 |
| Bent text and railings | Uncertain frames between two exposures repeat a real one | Real walking clip: rails stay straight |
| Shaky walking videos | The whole clip is read first, then follows a smooth path | Side sway −73% on a real clip |
| Colors | A scene model picks the look, a color model corrects light | Artificial gray photo: contrast 16.0 → 33.5 |
| File size | Photos fit within 1,920 pixels, videos use a 60% lower bitrate | Artificial photo: 1589 KB → 348 KB |
| Folders | **Subfolders by preset** applies at once | |

**Could get worse**

| What you may see | Why | Setting to try |
| --- | --- | --- |
| Photos have fewer pixels to crop | Smaller photos start on | Photo quality → **Smaller photos** off |
| Fast scenes look blocky in videos | Lower bitrate starts on | Video & audio → **Reduce file size** off |
| Dark photos need holding still | Several exposures | AI camera → **Enhance photos and videos** off |
| Colors look too strong | AI color | AI camera → **Enhance photos and videos** off |
| The edges of a walking clip are cropped | Stabilization needs a border | Video & audio → **Stabilization** off |
| The phone gets warm or fills up while filming | The temporary 4K file aims for up to 450 MB a minute. It is removed after the export | None yet |

Not measured yet: a real selfie, and a real video of small text.

## 1.0.12 · 2026-12-14

- Updates over Wi-Fi, and a check for updates in Settings.
- Pinch to zoom in gallery photos. The shutter animates on SHOOT.
- Added on 2026-12-18 without a new number: browse photos with taps or swipes, optional delete confirmation, and a fix for moving photos to Trash.
- **Known problem:** noisy selfies, and text or railings that bend in rendered videos. See 1.0.13.

## 1.0.11 · 2026-12-14

- Enhance photos offline, or move them to Trash, from the gallery.

## 1.0.10 · 2026-12-14

- The live picture stays smooth during an export.
- New takes no longer collide with repeated exports.

## 1.0.9 · 2026-12-14

- Less Night noise near bright edges.

## 1.0.8 · 2026-12-14

- **Night** look for low light. Complete borders on menu headers.

## 1.0.7 · 2026-12-14

- Exposure holds at capture speed. The live picture comes before exports.
- **Frontal** stays visible while recording. The padlock shows its status. SHOOT is white in every theme.

## 1.0.6 · 2026-12-14

- Switch lenses while recording.

## 1.0.5 · 2026-12-14

- Timestamp on captures. Looks preview while scrolling. **Frontal** replaces Flip.
- 90 fps videos by default on a 90 Hz screen, up to 240 fps.
- No outlines around bright edges. Straight edges on pans.

## 1.0.3 · 2026-12-14

- First version in this repository.
