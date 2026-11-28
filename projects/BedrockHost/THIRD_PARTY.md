# Third-party components and runtime downloads

The application includes or downloads these components:

- PowerNukkitX 3.0.6 server JAR, downloaded from its official GitHub release and verified against the published SHA-256.
- Java 21 ARM64 runtime package from EdgeCubePackage-JRE, downloaded on first launch and verified against the published archive size and SHA-256.
- Android ARM64 libdatachannel JNI library, built from the upstream OpenCollab source at commit 0eb42beb7f7b17e8b383ea848a52d1c2da0c8e7c during the GitHub Actions APK build. The Android ARM64 native library is extracted from the generated AAR and packaged into the APK.

PowerNukkitX is LGPL-3.0. The libdatachannel Java binding is MPL-2.0 and the native libdatachannel component is MPL-2.0. Refer to the upstream repositories for their complete notices and source.
