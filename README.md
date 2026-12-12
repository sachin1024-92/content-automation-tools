# Dono Cam test APK

This branch holds one file to install: `donocam-debug.apk`, the first test build of Dono Cam.
The source code is in pull request #5 (branch `claude/dono-cam`), not here.

Dono Cam records one take and saves it twice in `Movies/DonoCam`: once as a portrait video
and once as a landscape video. It has no ads and no internet permission.

## Install on an Android phone (Android 10 or newer)

1. Open `donocam-debug.apk` on this branch on the phone and download it.
2. Open the downloaded file. Android asks to allow installs from the browser or file
   manager; allow it for this one install.
3. Open Dono Cam and allow the camera and the microphone.

## What is and is not tested

- The build passed the unit tests and lint, and the app opened on an Android 14 emulator.
  That emulator has no back camera, so no video was recorded there.
- It has not been tried on a real phone yet. Recording and the second cut still need a
  first test.
- This is a debug build signed with a one-time key. A later test build may need the old
  one uninstalled first.

The workflow file on this branch only copies the APK from the tested build onto the
branch. The branch can be deleted once the app is merged or dropped.
