# BedrockHost — Android Bedrock Server

Native Android host app for the international Minecraft Bedrock server.

## First phase

- PowerNukkitX 3.0.6 Bedrock backend
- Java 21 ARM64 runtime installed on first launch
- Android ARM64 libdatachannel JNI library for NetherNet
- Default listener: TCP + UDP port 19132
- Listener binds to 0.0.0.0 so other devices on the LAN can reach it
- Query is disabled so its UDP socket cannot conflict with NetherNet media
- Xbox authentication enabled
- Foreground service independent of the Activity
- Persistent foreground notification with an explicit stop action
- Partial wake lock while initializing or running
- Saved port/memory settings and sticky service restoration after normal process reclaim
- Automatic restart with backoff if the PowerNukkitX child process exits unexpectedly
- TCP and UDP port availability checks before server startup
- Local TCP connect and UDP STUN response verification after startup
- Console, logs and server commands

The app does not bundle the JRE or server JAR. First initialization downloads both and verifies their published SHA-256 digests.

## Background persistence behaviour

Closing the management screen, pressing Home, switching apps, or swiping the Activity task from Recents does not send a stop command. The server is owned by the foreground service, which continues to show a persistent notification.

The service saves its last port and memory settings and uses START_STICKY, allowing Android to recreate it after a normal low-memory process reclaim. If the server child process exits unexpectedly while the service remains alive, the app schedules an automatic restart.

Android still owns the final lifecycle decisions. A user/system Force stop, reboot, uninstall, or device shutdown stops the listening sockets. An app cannot keep a port open after Android has force-stopped its UID. After reboot, open the app and start the server again. Battery-optimization exemption can reduce background restrictions but is not a guarantee against every OEM power manager or system action.

Keep the persistent server notification visible. Use its Stop server action or the in-app stop button to shut the server down cleanly.

## Port use and verification

The default is TCP 19132 for NetherNet signalling and UDP 19132 for media. Before launch the app attempts to bind both transports to 0.0.0.0; it refuses to proceed if either protocol is already occupied. After launch it sends a local TCP connection test and a UDP STUN Binding Request and only reports the port check as passed when both respond.

For other devices on the same Wi-Fi, use the phone's LAN IPv4 address and port 19132. Public Internet access is separate: your router or mobile carrier must permit inbound TCP and UDP. Router port forwarding may be required. Many cellular connections use CGNAT, which prevents unsolicited inbound connections even when the Android app is listening correctly.

## Build

Run gradle assembleDebug from this directory. The APK is written to app/build/outputs/apk/debug/app-debug.apk.

## First run

1. Install on a 64-bit ARM Android 8.0+ device.
2. Keep the phone online; first initialization downloads roughly 140 MB.
3. Tap the start international server button and wait for both TCP/UDP port checks to pass.
4. Use the phone's LAN IPv4 address from another device on the same Wi-Fi.
5. To close only the management UI, use Home or remove the Activity from Recents. Do not use Android's Force stop.
6. For better background stability, allow the app to ignore battery optimizations and set the manufacturer's app battery mode to Unrestricted/No restrictions where available.

## Current scope

This version hosts the international Bedrock server only. The NetEase China Edition adapter will be added after the international server is validated on-device with an actual client join and the port tests.

## Third-party components

- PowerNukkitX: https://github.com/PowerNukkitX/PowerNukkitX
- Java 21 ARM64 Android runtime: https://github.com/venti1112/EdgeCubePackage-JRE
- Android libdatachannel JNI: https://github.com/opencollab-incubator/libdatachannel-java
