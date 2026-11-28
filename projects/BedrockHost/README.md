# BedrockHost — Android Bedrock Server

Native Android host for an international Minecraft Bedrock dedicated server.

## First phase

- PowerNukkitX 3.0.6 backend with Bedrock 1.26.60 support
- Java 21 ARM64 runtime installed on first launch
- Default listener: 0.0.0.0:19132/UDP
- Xbox authentication enabled
- Foreground service and partial wake lock while running
- RakNet Unconnected Ping / Pong local port test
- Console log and command input

The APK does not bundle the JRE or server JAR. First initialization downloads both and verifies their published SHA-256 digests.

## Build

Run gradle assembleDebug from this directory. The APK is written to app/build/outputs/apk/debug/app-debug.apk.

## First run

1. Install the APK on a 64-bit ARM Android 8.0+ device.
2. Keep the phone online. First initialization downloads about 140 MB.
3. Tap the initialize-and-start button.
4. Wait for the server startup log.
5. Tap the RakNet port test. A valid Pong means the Bedrock listener is answering locally.
6. From another device on the same Wi-Fi, add a server using the phone's LAN IPv4 address and UDP port 19132.

Public Internet access is separate: the router or mobile carrier must allow inbound UDP. Many cellular networks use CGNAT and cannot accept unsolicited inbound connections.

## Current scope

This branch only starts the international Bedrock server. NetEase China Edition support is deliberately postponed until the standard Bedrock server passes the on-device port test.

## Third-party components

- PowerNukkitX: https://github.com/PowerNukkitX/PowerNukkitX
- Java 21 Android ARM64 runtime: https://github.com/venti1112/EdgeCubePackage-JRE
