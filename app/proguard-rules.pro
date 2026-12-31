# Release audit: framework manifest entry points are retained by AGP's generated
# rules. Room/KSP, kotlinx.serialization, Compose, DataStore and coroutines ship
# their consumer rules; generated serializer calls and Room constructors are
# checked in the merged release rules. Do not keep entire application packages.
#
# Fonts use public Android APIs, resources use compiled R references, and shader
# assets are loaded by their literal packaged paths. No application JNI or
# reflection-only members require an additional app-specific keep rule.
#
# Keep line/source metadata for usable retraced crash reports. The mapping for
# each delivered APK must be retained with that APK's SHA-256.
-keepattributes SourceFile,LineNumberTable
