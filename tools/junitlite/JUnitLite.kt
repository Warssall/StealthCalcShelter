// Offline-compatible subset of the JUnit 4 API + a reflective runner.
// This exists only because Maven Central is unreachable in the dev sandbox; the
// tests themselves are ordinary JUnit 4 tests compiled by Gradle in CI.
package org.junit

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class Test(
    val expected: kotlin.reflect.KClass<out Throwable> = Throwable::class,
    val timeout: Long = 0L,
)

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class Before

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class After

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class Ignore(val value: String = "")

object Assert {
    @JvmStatic
    fun fail(message: String?) {
        throw AssertionError(message ?: "assertion failed")
    }

    @JvmStatic
    fun assertTrue(condition: Boolean) = assertTrue(null, condition)

    @JvmStatic
    fun assertTrue(message: String?, condition: Boolean) {
        if (!condition) fail(message)
    }

    @JvmStatic
    fun assertTrue(condition: Boolean, message: String) {
        if (!condition) fail(message)
    }

    @JvmStatic
    fun assertFalse(condition: Boolean) = assertFalse(null, condition)

    @JvmStatic
    fun assertFalse(condition: Boolean, message: String) {
        if (condition) fail(message)
    }

    @JvmStatic
    fun assertFalse(message: String?, condition: Boolean) = assertTrue(message, !condition)

    @JvmStatic
    fun assertEquals(expected: Any?, actual: Any?) = assertEquals(null, expected, actual)

    @JvmStatic
    fun assertEquals(message: String?, expected: Any?, actual: Any?) {
        if (expected == null && actual == null) return
        if (expected != null && expected == actual) return
        fail((message ?: "") + " expected:<$expected> but was:<$actual>")
    }

    @JvmStatic
    fun assertEquals(expected: Long, actual: Long) {
        if (expected != actual) fail("expected:<$expected> but was:<$actual>")
    }

    @JvmStatic
    fun assertEquals(expected: Int, actual: Int) = assertEquals(null, expected.toLong(), actual.toLong())

    @JvmStatic
    fun assertEquals(message: String?, expected: Int, actual: Int) {
        if (expected != actual) fail((message ?: "") + " expected:<$expected> but was:<$actual>")
    }

    @JvmStatic
    fun assertEquals(expected: Double, actual: Double, delta: Double) = assertEquals(null, expected, actual, delta)

    @JvmStatic
    fun assertEquals(message: String?, expected: Double, actual: Double, delta: Double) {
        if (expected == actual) return
        if (Math.abs(expected - actual) <= delta) return
        fail((message ?: "") + " expected:<$expected> but was:<$actual>")
    }

    @JvmStatic
    fun assertNotNull(value: Any?) {
        if (value == null) fail("expected not null")
    }

    @JvmStatic
    fun assertNull(value: Any?) {
        if (value != null) fail("expected null but was <$value>")
    }

    @JvmStatic
    fun assertArrayEquals(expected: ByteArray, actual: ByteArray) {
        if (!expected.contentEquals(actual)) fail("byte arrays differ")
    }

    @JvmStatic
    fun assertArrayEquals(expected: CharArray, actual: CharArray) {
        if (!expected.contentEquals(actual)) fail("char arrays differ")
    }
}
