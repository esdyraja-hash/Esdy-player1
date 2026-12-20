# ESDY HQ Media Player
Build: push this folder to GitHub, run the Build APK action, download the APK from Artifacts.

v47.2: Smart Browser grabber now scans accessible HTML5 video/audio elements, currentSrc, and same-origin frames; shows a Grab button and explains when no direct source is exposed. Direct-file download engine, VLC playback and torrent engine remain separate. See `ESDY-v47.2-GRABBER-FIX-NOTES.txt`.

Streaming manifests, DRM and protected playback are not extracted. Cross-origin iframe contents are restricted by browser security.

Private signing keys are intentionally excluded. Debug builds use Gradle's standard debug key; configure release signing with private environment variables.
