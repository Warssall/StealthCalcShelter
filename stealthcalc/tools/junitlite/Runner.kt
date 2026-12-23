import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

fun main(args: Array<String>) {
    var passed = 0
    var failed = 0
    val failures = ArrayList<String>()
    for (className in args) {
        val clazz = Class.forName(className)
        if (clazz.isAnnotationPresent(Ignore::class.java)) {
            println("SKIP  $className (ignored)")
            continue
        }
        val methods = clazz.declaredMethods
        val befores = methods.filter { it.isAnnotationPresent(Before::class.java) }.sortedBy { it.name }
        val afters = methods.filter { it.isAnnotationPresent(After::class.java) }.sortedBy { it.name }
        val tests = methods.filter { it.isAnnotationPresent(Test::class.java) }.sortedBy { it.name }
        println("== $className (${tests.size} tests)")
        for (test in tests) {
            val instance = clazz.getDeclaredConstructor().newInstance()
            try {
                befores.forEach { it.invoke(instance) }
                test.invoke(instance)
                passed++
                println("  PASS  ${test.name}")
            } catch (e: java.lang.reflect.InvocationTargetException) {
                val cause = e.targetException ?: e
                if (cause is AssertionError) {
                    failed++
                    failures.add("${clazz.simpleName}.${test.name}: ${cause.message}")
                    println("  FAIL  ${test.name} -> ${cause.message}")
                } else {
                    failed++
                    failures.add("${clazz.simpleName}.${test.name}: $cause")
                    println("  ERROR ${test.name} -> $cause")
                }
            } catch (e: Throwable) {
                failed++
                failures.add("${clazz.simpleName}.${test.name}: $e")
                println("  ERROR ${test.name} -> $e")
            } finally {
                runCatching { afters.forEach { it.invoke(instance) } }
            }
        }
    }
    println()
    println("RESULT: $passed passed, $failed failed")
    if (failures.isNotEmpty()) {
        println("FAILURES:")
        failures.forEach { println(" - $it") }
    }
    if (failed > 0) System.exit(1)
}
