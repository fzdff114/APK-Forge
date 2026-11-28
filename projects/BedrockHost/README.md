# BedrockHost — Android Bedrock Server

Native Android host app for an international Minecraft Bedrock server.

## First phase

- PowerNukkitX 3.0.6 Bedrock backend (protocol 2225)
- Java 21 ARM64 runtime installed on first launch
- Android-native libdatachannel JNI library packaged in the APK for NetherNet
- NetherNet built-in signalling and ICE media transport
- TCP signalling and UDP media both use port 19132 by default
- Query is disabled so it cannot occupy the UDP gameplay socket
- Xbox authentication enabled
- Foreground service, partial wake lock, console logs and command input
- Local TCP connect and UDP STUN Binding response test

The APK contains the Android ARM64 libdatachannel native library. It downloads Java 21 (about 45 MB) and PowerNukkitX (about 94 MB) on first initialization and verifies their SHA-256 digests.

## Build

Run `gradle assembleDebug` from this directory. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## First run

1. Install on a 64-bit ARM Android 8.0+ device.
2. Keep the phone online; first initialization downloads roughly 140 MB.
3. Tap **初始化并启动国际版服务器** and wait until the console reports that the server has started.
4. Tap **检测本机 NetherNet TCP / UDP 端口**. Both checks must pass.
5. On another device on the same Wi-Fi, add the server using the phone's LAN IPv4 address and TCP/UDP port `19132`.

PowerNukkitX recommends at least 2 GB of server memory and 4 GB or more for comfortable operation. The app defaults to a 2 GB Java heap; leave enough memory for Android itself.

## Public Internet access

For players outside the local Wi-Fi, the host network must allow inbound TCP and UDP on port 19132. Router forwarding may be required. Mobile carriers often use CGNAT, in which case the phone cannot accept unsolicited inbound connections directly.

## Current scope

This version hosts the international Bedrock server only. The NetEase China Edition adapter will be added after this build is validated on the phone with the TCP and UDP checks and an actual client join.

## Third-party components

- PowerNukkitX: https://github.com/PowerNukkitX/PowerNukkitX
- Java 21 ARM64 Android runtime package: https://github.com/venti1112/EdgeCubePackage-JRE
- Android libdatachannel JNI: https://github.com/opencollab-incubator/libdatachannel-java
