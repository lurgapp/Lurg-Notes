# Lurg Notes Wear OS release rules.
# Classes referenced from AndroidManifest.xml and WorkManager are kept
# automatically by R8; these rules protect entry points that are resolved by
# name at runtime.

-keep class pro.lurg.notes.watch.NotesWatchApplication { *; }
-keep class pro.lurg.notes.watch.WatchSessionListener { *; }
-keep class pro.lurg.notes.watch.MainActivity { *; }

# Kotlin serialization-generated serializers for update manifests.
-keep class pro.lurg.notes.update.ApkRelease { *; }
-keep class pro.lurg.notes.update.ApkRelease$$serializer { *; }
