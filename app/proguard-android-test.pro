# Applied to the release build only with -PppmTestBuildType=release (see build.gradle.kts): the
# instrumented tests' APK resolves these from the app under test, unshrunk and by their names.
-keep class androidx.tracing.** { *; }
-keep class kotlin.** { *; }
