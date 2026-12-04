# StealthCalcShelter — R8 rules
#
# The app has no reflection-based frameworks (no AndroidX, no Compose, no JSON
# library), so only a couple of safety nets are required.
#
# 1. The single Activity is referenced from the manifest: R8 keeps it already,
#    but we make the intent explicit and keep its Kotlin metadata out of the way.
-keep class es.arena.stealthcalc.ui.CalculatorActivity { *; }
-keep class es.arena.stealthcalc.StealthCalcApplication { *; }

# 2. The engine is loaded only through direct calls; keeping the public API also
#    preserves the documented reconstruction of the AOSP calculator core so that
#    future instrumentation tests can drive it reflectively if needed.
-keep class es.arena.stealthcalc.core.engine.** { *; }
-keep class es.arena.stealthcalc.calculator.** { *; }

# 3. Do not strip line numbers / source file names: readable stack traces are
#    worth more than a few kilobytes in a security-sensitive app.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 4. Silence the missing-class warnings from optional JDK/Android APIs.
-dontwarn java.beans.**
-dontwarn javax.annotation.**
