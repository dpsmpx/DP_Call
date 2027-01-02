# DP Call local WebRTC Java repair

This patch describes the pinned Java audio adapter. The [RC6 microphone fix](../../CHANGELOG.md#210-rc6) lives in the application WebRTC integration and checks the resulting track state. See the [build sequence](../../README.md#сборка) and [call architecture](../../docs/ARCHITECTURE.md).

Source: GetStream/webrtc-android tag 1.3.10, commit 5d388e533d87f857e7de4a729630200cf9766369.
Original blobs JavaAudioDeviceModule.java 5e455aa93d7bb12991f69d9be4893b21d412210f and WebRtcAudioRecord.java 0086529f8578f68abc84fe45200cc481de05886f.
Original copyright headers preserved; GetStream LICENSE included. WebRTC BSD headers refer to upstream LICENSE/PATENTS/AUTHORS (https://webrtc.googlesource.com/src/).
Only JavaAudioDeviceModule and WebRtcAudioRecord including nested classes replaced. Existing public constructors and JNI methods preserved; overloaded constructor forwards raw callback. Direct buffer view allocated once per audio thread, callback gated by keepAlive and ADM mute; samples fallback uses direct-buffer get rather than array(). RuntimeException disables failing callback, not the call. AAR repacked from exact Maven 1.3.10, all JNI binaries and other entries retained. No native rebuild. Not a new upstream release. Verify CI, physical microphone/remote callback delivery, license notices and performance before enabling UI.
