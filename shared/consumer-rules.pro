# Gson models in the shared notes API. Gson resolves fields and generic types
# by reflection at runtime, so these names must survive R8 in both apps.
-keep class pro.lurg.notes.shared.Session { *; }
-keep class pro.lurg.notes.shared.Credentials { *; }
-keep class pro.lurg.notes.shared.Refresh { *; }
-keep class pro.lurg.notes.shared.Change { *; }
-keep class pro.lurg.notes.shared.WriteResult { *; }
-keep class pro.lurg.notes.shared.Delta { *; }
-keep class pro.lurg.notes.shared.WearChallenge { *; }
-keep class pro.lurg.notes.shared.WearPairInfo { *; }
-keep class pro.lurg.notes.shared.WearExchange { *; }
-keep class pro.lurg.notes.shared.WearDevice { *; }
-keep class pro.lurg.notes.shared.WearApproval { *; }
-keep class pro.lurg.notes.shared.WearPoll { *; }
-keep class pro.lurg.notes.shared.LurgPairRequest { *; }
-keep class pro.lurg.notes.shared.LurgPairExchange { *; }
-keep class pro.lurg.notes.shared.LurgNoteEnvelope { *; }
-keep class pro.lurg.notes.shared.LurgTombstone { *; }
-keep class pro.lurg.notes.shared.LurgNotePage { *; }

# WorkManager instantiates this worker from its class name.
-keep class pro.lurg.notes.update.NativeUpdateWorker { *; }
# PackageInstaller result receiver referenced from both manifests.
-keep class pro.lurg.notes.update.NativeInstallStatusReceiver { *; }

# Kotlin serialization-generated serializers for update manifests.
-keep class pro.lurg.notes.update.ApkRelease { *; }
-keep class pro.lurg.notes.update.ApkRelease$$serializer { *; }
