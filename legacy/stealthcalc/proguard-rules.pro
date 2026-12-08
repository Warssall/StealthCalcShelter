# Reglas ProGuard / R8 para StealthCalcShelter
# Mantener el manejador XML android:onClick="onButtonClick" de los botones de la calculadora AOSP
-keepclassmembers class es.arena.stealthcalc.Calculator2 {
    public void onButtonClick(android.view.View);
}

# Mantener vistas personalizadas referenciadas en layouts XML
-keep class es.arena.stealthcalc.AlignedTextView { *; }
-keep class es.arena.stealthcalc.CalculatorDisplay { *; }
-keep class es.arena.stealthcalc.CalculatorFormula { *; }
-keep class es.arena.stealthcalc.CalculatorPadViewPager { *; }
-keep class es.arena.stealthcalc.CalculatorResult { *; }
-keep class es.arena.stealthcalc.CalculatorScrollView { *; }
-keep class es.arena.stealthcalc.DragLayout { *; }

# Eliminar trazas de depuración/verbose en compilación release para evitar fugas en logcat
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
