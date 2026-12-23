/*
 * Copyright (C) 2015 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package es.arena.stealthcalc.core.engine

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log

import java.text.DecimalFormatSymbols
import java.util.HashMap
import java.util.Locale

/**
 * Collection of mapping functions between key ids, characters, internationalized
 * and non-internationalized characters, etc.
 *
 *
 * KeyMap instances are not meaningful; everything here is static.
 * All functions are either pure, or are assumed to be called only from a single UI thread.
 */
@SuppressLint("StaticFieldLeak") // TODO: Fix static field leak
@Suppress("MemberVisibilityCanBePrivate") // I like to use kdoc [] references
object KeyMaps {

    /**
     * Value returned by [digVal] function when the key checked is not a digit key (not 0-9)
     */
    const val NOT_DIGIT: Int = 10

    /**
     * Sentinel returned when a character does not map to any key. Mirrors android.view.View.NO_ID
     * (-1) so that callers relying on the original AOSP contract keep working.
     */
    const val NO_ID: Int = -1

    /**
     * The utf-8 elipsis string ...
     */
    const val ELLIPSIS: String = "\u2026"

    /**
     * The utf-8 minus sign
     */
    const val MINUS_SIGN: Char = '\u2212'

    // The following two are only used for recognizing additional
    // input characters from a physical keyboard.  They are not used
    // for output internationalization.
    /**
     * The locale-dependent decimal point character.
     */
    private var mDecimalPt: Char = ' '

    /**
     * The π character.
     */
    private var mPiChar: Char = ' '

    /**
     * Character used as a placeholder for digits that are currently unknown in a result that
     * is being computed.  We initially generate blanks, and then use this as a replacement
     * during final translation.
     *
     *
     * Note: the character must correspond closely to the width of a digit,
     * otherwise the UI will visibly shift once the computation is finished.
     */
    private const val CHAR_DIGIT_UNKNOWN = '\u2007'

    /**
     * Map typed function name strings to corresponding button ids.
     * We (now redundantly?) include both localized and English names.
     */
    private var sKeyValForFun: HashMap<String, Int>? = null

    /**
     * Localized result string corresponding to a character in the calculator result.
     * The string values in the map are expected to be one character long.
     */
    private var sOutputForResultChar: HashMap<Char, String>? = null

    /**
     * Locale corresponding to preceding map and character constants.
     * We recompute the map if this is not the current locale.
     */
    private var sLocaleForMaps: Locale? = null

    /**
     * Map key id to corresponding (internationalized) display string. Pure function. We branch on
     * the value of our parameter [id] and return the internationalized strings retrieved from our
     * resources which correspond to the function invoked using the key with the resource ID [id].
     * If we do not recognize the key we return the empty string.
     *
     * @param context [Context] to use to access string resources.
     * @param id Resource ID of the key we are interested in.
     * @return internationalized String to display for the key with resource ID [id].
     */
    fun toString(@Suppress("UNUSED_PARAMETER") context: Context?, id: Int): String {
        when (id) {
            EngineKeys.const_pi -> return EngineStrings.const_pi
            EngineKeys.const_e -> return EngineStrings.const_e
            EngineKeys.op_sqrt -> return EngineStrings.op_sqrt
            EngineKeys.op_fact -> return EngineStrings.op_fact
            EngineKeys.op_pct -> return EngineStrings.op_pct
            EngineKeys.fun_sin -> return EngineStrings.fun_sin + EngineStrings.lparen
            EngineKeys.fun_cos -> return EngineStrings.fun_cos + EngineStrings.lparen
            EngineKeys.fun_tan -> return EngineStrings.fun_tan + EngineStrings.lparen
            EngineKeys.fun_arcsin -> return EngineStrings.fun_arcsin + EngineStrings.lparen
            EngineKeys.fun_arccos -> return EngineStrings.fun_arccos + EngineStrings.lparen
            EngineKeys.fun_arctan -> return EngineStrings.fun_arctan + EngineStrings.lparen
            EngineKeys.fun_ln -> return EngineStrings.fun_ln + EngineStrings.lparen
            EngineKeys.fun_log -> return EngineStrings.fun_log + EngineStrings.lparen
            EngineKeys.fun_exp ->
                // Button label doesn't work.
                return EngineStrings.exponential + EngineStrings.lparen

            EngineKeys.lparen -> return EngineStrings.lparen
            EngineKeys.rparen -> return EngineStrings.rparen
            EngineKeys.op_pow -> return EngineStrings.op_pow
            EngineKeys.op_mul -> return EngineStrings.op_mul
            EngineKeys.op_div -> return EngineStrings.op_div
            EngineKeys.op_add -> return EngineStrings.op_add
            EngineKeys.op_sub -> return EngineStrings.op_sub
            EngineKeys.op_sqr ->
                // Button label doesn't work.
                return EngineStrings.squared

            EngineKeys.dec_point -> return EngineStrings.dec_point
            EngineKeys.digit_0 -> return EngineStrings.digit_0
            EngineKeys.digit_1 -> return EngineStrings.digit_1
            EngineKeys.digit_2 -> return EngineStrings.digit_2
            EngineKeys.digit_3 -> return EngineStrings.digit_3
            EngineKeys.digit_4 -> return EngineStrings.digit_4
            EngineKeys.digit_5 -> return EngineStrings.digit_5
            EngineKeys.digit_6 -> return EngineStrings.digit_6
            EngineKeys.digit_7 -> return EngineStrings.digit_7
            EngineKeys.digit_8 -> return EngineStrings.digit_8
            EngineKeys.digit_9 -> return EngineStrings.digit_9
            else -> return ""
        }
    }

    /**
     * Map key id to a single byte, somewhat human readable, description. Used to serialize
     * expressions in the database. The result is in the range 0x20-0x7f. We branch on the
     * value of our parameter [id] and assign a [Char] value for the key with that resource
     * ID. When done we return the [Byte] conversion of that [Char] to the caller.
     *
     * @param id Resource ID of the key we are interested in.
     * @return a one [Byte] representation of the key.
     */
    fun toByte(id: Int): Byte {
        val result: Char
        // We only use characters with single-byte UTF8 encodings in the range 0x20-0x7F.
        when (id) {
            EngineKeys.const_pi -> result = 'p'
            EngineKeys.const_e -> result = 'e'
            EngineKeys.op_sqrt -> result = 'r'
            EngineKeys.op_fact -> result = '!'
            EngineKeys.op_pct -> result = '%'
            EngineKeys.fun_sin -> result = 's'
            EngineKeys.fun_cos -> result = 'c'
            EngineKeys.fun_tan -> result = 't'
            EngineKeys.fun_arcsin -> result = 'S'
            EngineKeys.fun_arccos -> result = 'C'
            EngineKeys.fun_arctan -> result = 'T'
            EngineKeys.fun_ln -> result = 'l'
            EngineKeys.fun_log -> result = 'L'
            EngineKeys.fun_exp -> result = 'E'
            EngineKeys.lparen -> result = '('
            EngineKeys.rparen -> result = ')'
            EngineKeys.op_pow -> result = '^'
            EngineKeys.op_mul -> result = '*'
            EngineKeys.op_div -> result = '/'
            EngineKeys.op_add -> result = '+'
            EngineKeys.op_sub -> result = '-'
            EngineKeys.op_sqr -> result = '2'
            else -> throw AssertionError("Unexpected key id")
        }
        return result.code.toByte()
    }

    /**
     * Map single byte encoding generated by key id generated by toByte back to key id. Used to
     * de-serialize expressions read from the database. We branch on the [Char] value of our
     * parameter [b] returning the resource ID of the key which corresponds to it.
     *
     * @param b one [Byte] representation of the key.
     * @return the resource id of the key that our parameter [b] represents.
     */
    fun fromByte(b: Byte): Int {
        when (b.toInt().toChar()) {
            'p' -> return EngineKeys.const_pi
            'e' -> return EngineKeys.const_e
            'r' -> return EngineKeys.op_sqrt
            '!' -> return EngineKeys.op_fact
            '%' -> return EngineKeys.op_pct
            's' -> return EngineKeys.fun_sin
            'c' -> return EngineKeys.fun_cos
            't' -> return EngineKeys.fun_tan
            'S' -> return EngineKeys.fun_arcsin
            'C' -> return EngineKeys.fun_arccos
            'T' -> return EngineKeys.fun_arctan
            'l' -> return EngineKeys.fun_ln
            'L' -> return EngineKeys.fun_log
            'E' -> return EngineKeys.fun_exp
            '(' -> return EngineKeys.lparen
            ')' -> return EngineKeys.rparen
            '^' -> return EngineKeys.op_pow
            '*' -> return EngineKeys.op_mul
            '/' -> return EngineKeys.op_div
            '+' -> return EngineKeys.op_add
            '-' -> return EngineKeys.op_sub
            '2' -> return EngineKeys.op_sqr
            else -> throw AssertionError("Unexpected single byte operator encoding")
        }
    }

    /**
     * Map key id to corresponding (internationalized) descriptive string that can be used to
     * correctly read aloud a formula. Only used for operators and individual characters; not
     * used inside constants. Returns null when we don't need a descriptive string. Pure function.
     * We branch on the value of our parameter [id] returning the string read from our resources
     * which describes the key with the ID [id].
     *
     * @param context [Context] to use to access string resources.
     * @param id Resource ID of the key we are interested in.
     * @return internationalized String describing the function represented by the key with ID [id].
     */
    fun toDescriptiveString(@Suppress("UNUSED_PARAMETER") context: Context?, id: Int): String? {
        when (id) {
            EngineKeys.op_fact -> return EngineStrings.desc_op_fact
            EngineKeys.fun_sin -> return (EngineStrings.desc_fun_sin
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_cos -> return (EngineStrings.desc_fun_cos
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_tan -> return (EngineStrings.desc_fun_tan
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_arcsin -> return (EngineStrings.desc_fun_arcsin
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_arccos -> return (EngineStrings.desc_fun_arccos
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_arctan -> return (EngineStrings.desc_fun_arctan
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_ln -> return (EngineStrings.desc_fun_ln
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_log -> return (EngineStrings.desc_fun_log
                + " " + EngineStrings.desc_lparen)

            EngineKeys.fun_exp -> return (EngineStrings.desc_fun_exp
                + " " + EngineStrings.desc_lparen)

            EngineKeys.lparen -> return EngineStrings.desc_lparen
            EngineKeys.rparen -> return EngineStrings.desc_rparen
            EngineKeys.op_pow -> return EngineStrings.desc_op_pow
            EngineKeys.dec_point -> return EngineStrings.desc_dec_point
            else -> return null
        }
    }

    /**
     * Does a button id correspond to a binary operator? Pure function. We return *true* when the
     * key with resource ID [id] is one of the five binary operators: the power operator, multiply,
     * divide, add, or subtract. Otherwise we return *false*.
     *
     * @param id Resource ID of the key we are interested in.
     * @return *true* if the key is one of the five binary operators.
     */
    fun isBinary(id: Int): Boolean {
        return when (id) {
            EngineKeys.op_pow, EngineKeys.op_mul, EngineKeys.op_div, EngineKeys.op_add, EngineKeys.op_sub -> true
            else -> false
        }
    }

    /**
     * Does a button id correspond to a trig function? Pure function. We return *true* when the
     * key with resource ID [id] is one of the six trig functions: sin, cos, tan, arcsin, arcsos,
     * or arctan. Otherwise we return *false*.
     *
     * @param id Resource ID of the key we are interested in.
     * @return *true* if the key is one of the six trig functions.
     */
    fun isTrigFunc(id: Int): Boolean {
        return when (id) {
            EngineKeys.fun_sin, EngineKeys.fun_cos, EngineKeys.fun_tan, EngineKeys.fun_arcsin,
            EngineKeys.fun_arccos, EngineKeys.fun_arctan -> true

            else -> false
        }
    }

    /**
     * Does a button id correspond to a function that introduces an implicit lparen? Pure function.
     * If our [isTrigFunc] method returns *true* for [id] (indicating that it corresponds to a trig
     * function: sin, cos, tan, arcsin, arcsos, or arctan) we return *true* to the caller. If the
     * function is ln, log, or exp we returns *true* to the caller. Otherwise we return *false*.
     *
     * @param id Resource ID of the key we are interested in.
     * @return *true* if the key is one which includes an implicit lparen at its end.
     */
    fun isFunc(id: Int): Boolean {
        if (isTrigFunc(id)) {
            return true
        }
        return when (id) {
            EngineKeys.fun_ln, EngineKeys.fun_log, EngineKeys.fun_exp -> true
            else -> false
        }
    }

    /**
     * Does a button id correspond to a prefix operator? Pure function. We return *true* if the key
     * is a prefix operator: either the sqrt function or unary minus. Otherwise we return *false*.
     *
     * @param id Resource ID of the key we are interested in.
     * @return *true* if the key is a prefix operator.
     */
    fun isPrefix(id: Int): Boolean {
        return when (id) {
            EngineKeys.op_sqrt, EngineKeys.op_sub -> true
            else -> false
        }
    }

    /**
     * Does a button id correspond to a suffix operator? Pure function. We return *true* if the key
     * is a suffix operator: factorial, percent, or square. Otherwise we return *false*.
     *
     * @param id Resource ID of the key we are interested in.
     * @return *true* if the key is a suffix operator.
     */
    fun isSuffix(id: Int): Boolean {
        return when (id) {
            EngineKeys.op_fact, EngineKeys.op_pct, EngineKeys.op_sqr -> true
            else -> false
        }
    }

    /**
     * Map key id to digit or NOT_DIGIT. Pure function. We return the [Int] value 0-9 of digit keys,
     * or NOT_DIGIT (10) if the key is not a digit key.
     *
     * @param id Resource ID of the key we are interested in.
     * @return [Int] value 0-9 of digit keys, or NOT_DIGIT (10) if the key is not a digit key.
     */
    fun digVal(id: Int): Int {
        return when (id) {
            EngineKeys.digit_0 -> 0
            EngineKeys.digit_1 -> 1
            EngineKeys.digit_2 -> 2
            EngineKeys.digit_3 -> 3
            EngineKeys.digit_4 -> 4
            EngineKeys.digit_5 -> 5
            EngineKeys.digit_6 -> 6
            EngineKeys.digit_7 -> 7
            EngineKeys.digit_8 -> 8
            EngineKeys.digit_9 -> 9
            else -> NOT_DIGIT
        }
    }

    /**
     * Map digit to corresponding key. Inverse of [digVal]. Pure function.
     *
     * @param v the [Int] (0-9) digit that we want to map to its key.
     * @return the resource ID of the key that cooresponds to [v], or [KeyMaps.NO_ID]
     */
    fun keyForDigVal(v: Int): Int {
        return when (v) {
            0 -> EngineKeys.digit_0
            1 -> EngineKeys.digit_1
            2 -> EngineKeys.digit_2
            3 -> EngineKeys.digit_3
            4 -> EngineKeys.digit_4
            5 -> EngineKeys.digit_5
            6 -> EngineKeys.digit_6
            7 -> EngineKeys.digit_7
            8 -> EngineKeys.digit_8
            9 -> EngineKeys.digit_9
            else -> KeyMaps.NO_ID
        }
    }

    /**
     * Return the button id corresponding to the supplied character or return NO_ID. Called only by
     * UI thread. First we call our method [validateMaps] to make sure that our maps of characters
     * to resource ID match the current locale. Then if [c] is a digit character we initalize our
     * `val i` to the *int* value in radix 10 that is represents and return the resource ID of the
     * key that produces `i` that our [keyForDigVal] method returns. Otherwise we branch on the
     * value of [c] returning the resource ID that each [Char] produces with special checks for
     * when [c] is the localized decimal point character in [mDecimalPt] in order to return the
     * key ID EngineKeys.dec_point, and for the pi character in [mPiChar] in order to return the key ID
     * EngineKeys.const_pi. If [c] is not a character we expect we return [KeyMaps.NO_ID].
     *
     * @param c [Char] whose button ID we want to locate.
     * @return the resource ID of the button which produces the character [c].
     */
    fun keyForChar(c: Char): Int {
        validateMaps()
        if (Character.isDigit(c)) {
            val i = Character.digit(c, 10)
            return keyForDigVal(i)
        }
        when (c) {
            '.', ',' -> return EngineKeys.dec_point
            '-', MINUS_SIGN -> return EngineKeys.op_sub
            '+' -> return EngineKeys.op_add
            '*', '\u00D7' // MULTIPLICATION SIGN
            -> return EngineKeys.op_mul

            '/', '\u00F7' // DIVISION SIGN
            -> return EngineKeys.op_div
            // We no longer localize function names, so they can't start with an 'e' or 'p'.
            'e', 'E' -> return EngineKeys.const_e
            'p', 'P' -> return EngineKeys.const_pi
            '^' -> return EngineKeys.op_pow
            '!' -> return EngineKeys.op_fact
            '%' -> return EngineKeys.op_pct
            '(' -> return EngineKeys.lparen
            ')' -> return EngineKeys.rparen
            else -> {
                if (c == mDecimalPt) return EngineKeys.dec_point
                return if (c == mPiChar) EngineKeys.const_pi else KeyMaps.NO_ID
                // pi is not translated, but it might be type-able on a Greek keyboard,
                // or pasted in, so we check ...
            }
        }
    }

    /**
     * Ensure that the preceding map and character constants correspond to the current locale.
     * Called only by UI thread. We initialize our `val locale` to the current value of the
     * default locale, and if it is equal to our field [sLocaleForMaps] we return having done
     * nothing (the default locale has not changed since we were last called). Otherwise we go
     * through our maps [sKeyValForFun], [sKeyValForFun], [sOutputForResultChar], and
     * [sOutputForResultChar] initializing them to the values they need to have for the current
     * locale. We also set our fields [mDecimalPt], and [mPiChar] to their localized values.
     * When done we set [sLocaleForMaps] to `locale` so we need not repeat this until the locale
     * changes again.
     */
    internal fun validateMaps() {
        val locale = Locale.getDefault()
        if (locale == sLocaleForMaps) return

        sKeyValForFun = HashMap()
        (sKeyValForFun ?: return)["sin"] = EngineKeys.fun_sin
        (sKeyValForFun ?: return)["cos"] = EngineKeys.fun_cos
        (sKeyValForFun ?: return)["tan"] = EngineKeys.fun_tan
        (sKeyValForFun ?: return)["arcsin"] = EngineKeys.fun_arcsin
        (sKeyValForFun ?: return)["arccos"] = EngineKeys.fun_arccos
        (sKeyValForFun ?: return)["arctan"] = EngineKeys.fun_arctan
        (sKeyValForFun ?: return)["asin"] = EngineKeys.fun_arcsin
        (sKeyValForFun ?: return)["acos"] = EngineKeys.fun_arccos
        (sKeyValForFun ?: return)["atan"] = EngineKeys.fun_arctan
        (sKeyValForFun ?: return)["ln"] = EngineKeys.fun_ln
        (sKeyValForFun ?: return)["log"] = EngineKeys.fun_log
        (sKeyValForFun ?: return)["sqrt"] = EngineKeys.op_sqrt // special treatment
        // Labels come from EngineStrings (locale-independent by design); no view introspection.
        for (key in listOf(
            EngineKeys.fun_sin, EngineKeys.fun_cos, EngineKeys.fun_tan,
            EngineKeys.fun_arcsin, EngineKeys.fun_arccos, EngineKeys.fun_arctan,
            EngineKeys.fun_ln, EngineKeys.fun_log
        )) {
            (sKeyValForFun ?: return)[toString(null, key)] = key
        }

        // Set locale-dependent character "constants"
        mDecimalPt = DecimalFormatSymbols.getInstance().decimalSeparator
        // We recognize this in keyboard input, even if we use
        // a different character.
        mPiChar = 0.toChar()
        val piString = EngineStrings.const_pi
        if (piString.length == 1) {
            mPiChar = piString[0]
        }

        sOutputForResultChar = HashMap()
        (sOutputForResultChar ?: return)['e'] = "E"
        (sOutputForResultChar ?: return)['E'] = "E"
        (sOutputForResultChar ?: return)[' '] = CHAR_DIGIT_UNKNOWN.toString()
        (sOutputForResultChar ?: return)[ELLIPSIS[0]] = ELLIPSIS
        // Translate numbers for fraction display, but not the separating slash, which appears
        // to be universal.  We also do not translate the ln, sqrt, pi
        (sOutputForResultChar ?: return)['/'] = "/"
        (sOutputForResultChar ?: return)['('] = "("
        (sOutputForResultChar ?: return)[')'] = ")"
        (sOutputForResultChar ?: return)['l'] = "l"
        (sOutputForResultChar ?: return)['n'] = "n"
        (sOutputForResultChar
            ?: return)[','] = DecimalFormatSymbols.getInstance().groupingSeparator.toString()
        (sOutputForResultChar ?: return)['\u221A'] = "\u221A" // SQUARE ROOT
        (sOutputForResultChar ?: return)['\u03C0'] = "\u03C0" // GREEK SMALL LETTER PI
        (sOutputForResultChar ?: return)['-'] = "\u2212"
        (sOutputForResultChar ?: return)['.'] = mDecimalPt.toString()
        for (i in 0..9) {
            (sOutputForResultChar ?: return)[('0'.code + i).toChar()] = i.toString()
        }

        sLocaleForMaps = locale
    }

    /**
     * Return function button id for the substring of [s] starting at [pos] and ending with the
     * next "(".  Return NO_ID if there is none.
     * We currently check for both (possibly localized) button labels, and standard English names.
     * (They should currently be the same, and hence this is currently redundant.) Callable only
     * from UI thread. First we call our method [validateMaps] to ensure that the [sKeyValForFun]
     * map is up to date with the current default locale. Then we initialize our `val parenPos` by
     * finding the index in [s] of the next '(' left paren starting from [pos]. If `parenPos` is
     * not equal to -1 (a paren was found) we initialize our `val funString` with the substring of
     * [s] between [pos] and `parenPos` then return the resource ID stored under the key `funString`
     * in [sKeyValForFun] or [KeyMaps.NO_ID] if it is *null*. If `parenPos` is equal to -1 (no paren
     * was found in [s]) we also return [KeyMaps.NO_ID].
     *
     * @param s String to search for a function string.
     * @param pos Index into [s] to start our search for a function name.
     * @return Resource ID of the button which produces the function we found in [s] or [KeyMaps.NO_ID]
     * if we did not find one.
     */
    fun funForString(s: String, pos: Int): Int {
        validateMaps()
        val parenPos = s.indexOf('(', pos)
        if (parenPos != -1) {
            val funString = s.substring(pos, parenPos)
            return sKeyValForFun!![funString] ?: return KeyMaps.NO_ID
        }
        return KeyMaps.NO_ID
    }

    /**
     * Return the localization of the string [s] representing a numeric answer. Callable only from
     * UI thread. A trailing e is treated as the mathematical constant, not an exponent. First we
     * initialize our `val result` with a new instance of [StringBuilder], initialize our `val len`
     * to the length of [s], and then we call our method [validateMaps] to ensure that the map
     * [sOutputForResultChar] is up to date with the current default locale. Then we loop over `i`
     * from 0 until `len`:
     * - We initialize our `val c` to the `i`'th [Char] in [s].
     * - If this is the last character in [s] and is an 'e' we skip it.
     * - Otherwise we initialize our `val translation` to the localized string stored under the key
     * `c` in [sOutputForResultChar]
     * - If `translation` is *null* we log the fact we found a bad character and just append `c` to
     * `result`, otherwise we append `translation` to `result`.
     *
     * When done with all the [Char] in [s] we return the string value of `result` to the caller.
     *
     * @param s The numeric string we want to localize.
     * @return The localized string version of [s].
     */
    fun translateResult(s: String): String {
        val result = StringBuilder()
        val len = s.length
        validateMaps()
        for (i in 0 until len) {
            val c = s[i]
            if (i >= len - 1 && c == 'e') continue // last character is 'e', ignore it.

            val translation = sOutputForResultChar!![c]
            if (translation == null) {
                // Hardened: do not log user input characters to logcat.
                result.append(c)
            } else {
                result.append(translation)
            }
        }
        return result.toString()
    }

}
