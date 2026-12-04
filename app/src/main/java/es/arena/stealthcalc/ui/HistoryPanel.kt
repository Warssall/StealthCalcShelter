/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * History screen: paged, searchable list backed by [HistoryRepository] (SQLite). Entries can be
 * pinned, copied, inserted back into the calculator or removed; a long press reveals bulk actions.
 */
package es.arena.stealthcalc.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import es.arena.stealthcalc.calculator.HistoryEntry
import es.arena.stealthcalc.calculator.HistoryRepository
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.GlassCard
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

@SuppressLint("ViewConstructor")
class HistoryPanel(
    context: Context,
    private val palette: AppColors,
    private val history: HistoryRepository,
    private val hapticsEnabled: Boolean,
    private val onRestoreExpression: (String) -> Unit,
    private val onClose: () -> Unit,
    private val onAnnounce: (String) -> Unit,
) : FrameLayout(context) {

    private val listContainer = LinearLayout(context)
    private val emptyView = TextView(context)
    private var query: String = ""

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), px(12f), px(16f), 0)
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "Historial"
            setTextColor(palette.textPrimary)
            textSize = 24f
            typeface = Type.display()
        })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(actionChip("Borrar todo") {
            history.clear()
            reload()
            onAnnounce("Historial borrado")
        })
        header.addView(View(context).also { }.apply { layoutParams = LinearLayout.LayoutParams(px(8f), 1) })
        header.addView(closeButton())
        root.addView(header)

        val searchBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = px(16f).toFloat()
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
                setStroke(px(1f).coerceAtLeast(1), palette.glassBorder)
            }
            setPadding(px(12f), px(2f), px(12f), px(2f))
            setPadding(px(12f), px(8f), px(12f), px(8f))
        }
        searchBox.addView(IconView(context, IconKind.SEARCH).apply {
            tint = palette.textTertiary
        }, LinearLayout.LayoutParams(px(18f), px(18f)).apply { marginEnd = px(8f) })
        val search = EditText(context).apply {
            hint = "Buscar una operación…"
            setHintTextColor(palette.textTertiary)
            setTextColor(palette.textPrimary)
            textSize = 15f
            background = null
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim().orEmpty()
                    reload()
                }
            })
        }
        searchBox.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(searchBox, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(12f)
        })

        val scroll = ScrollView(context).apply { isFillViewport = true; clipToPadding = false }
        listContainer.orientation = LinearLayout.VERTICAL
        listContainer.setPadding(0, px(8f), 0, px(24f))
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        emptyView.text = "Aún no hay operaciones.\nTus cálculos aparecerán aquí automáticamente."
        emptyView.setTextColor(palette.textTertiary)
        emptyView.textSize = 14f
        emptyView.typeface = Type.body()
        emptyView.gravity = Gravity.CENTER
        emptyView.setPadding(px(24f), px(48f), px(24f), px(24f))
        listContainer.addView(emptyView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        reload()
    }

    fun reload() {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val entries = if (query.isEmpty()) history.loadAll(300) else history.search(query)
        // Remove every child except the empty placeholder that is re-added at the end.
        listContainer.removeAllViews()
        var pinnedHeader = false
        var historyHeader = false
        for (entry in entries) {
            if (entry.pinned && !pinnedHeader) {
                listContainer.addView(sectionLabel("Fijadas"))
                pinnedHeader = true
            }
            if (!entry.pinned && !historyHeader) {
                listContainer.addView(sectionLabel(if (pinnedHeader) "Recientes" else "Todas"))
                historyHeader = true
            }
            listContainer.addView(entryRow(entry))
        }
        if (entries.isEmpty()) {
            emptyView.text = if (query.isEmpty()) {
                "Aún no hay operaciones.\nTus cálculos aparecerán aquí automáticamente."
            } else {
                "Sin resultados para «$query»."
            }
            listContainer.addView(emptyView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (pinnedHeader || historyHeader) {
            listContainer.addView(TextView(context).apply {
                text = "${entries.size} operación(es)"
                setTextColor(palette.textTertiary)
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(0, px(12f), 0, px(8f))
            })
        }
    }

    private fun sectionLabel(text: String): View {
        val dd = resources.displayMetrics.density
        fun px(dp: Float) = (dp * dd).toInt()
        return TextView(context).apply {
        this.text = text.uppercase()
        setTextColor(palette.textTertiary)
        textSize = 10.5f
        letterSpacing = 0.12f
        typeface = Type.title()
        setPadding(px(4f), px(12f), 0, px(4f))
        }
    }

    private fun entryRow(entry: HistoryEntry): View {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val card = GlassCard(context, radiusDp = 16f).apply {
            setCardColors(palette)
            setPadding(px(14f), px(10f), px(10f), px(10f))
            isClickable = true
            setOnClickListener {
                onRestoreExpression(entry.expression)
                onClose()
                Haptics.confirm(this, hapticsEnabled)
            }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = entry.expression
            setTextColor(palette.textSecondary)
            textSize = 13.5f
            typeface = Type.body()
            maxLines = 2
        })
        texts.addView(TextView(context).apply {
            text = entry.result
            setTextColor(palette.textPrimary)
            textSize = 19f
            typeface = Type.display()
            maxLines = 2
        })
        val stamp = TextView(context).apply {
            text = formatTimestamp(entry.timestamp)
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            typeface = Type.body()
        }
        texts.addView(stamp)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(smallIcon(if (entry.pinned) IconKind.STAR else IconKind.PIN, if (entry.pinned) "Desfijar" else "Fijar") {
            history.togglePin(entry.id)
            reload()
        })
        actions.addView(smallIcon(IconKind.COPY, "Copiar") {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Resultado", entry.result))
            onAnnounce("Resultado copiado")
        })
        actions.addView(smallIcon(IconKind.DELETE, "Eliminar") {
            history.delete(entry.id)
            reload()
        })
        row.addView(actions)
        card.addView(row)
        return card.also {
            it.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(6f)
            }
        }
    }

    private fun smallIcon(kind: IconKind, description: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val size = (30 * d).toInt()
        val container = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            isClickable = true
            contentDescription = description
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
        container.addView(IconView(context, kind).apply { tint = palette.textTertiary },
            FrameLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt(), Gravity.CENTER))
        return container
    }

    private fun actionChip(label: String, action: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            text = label
            setTextColor(palette.danger)
            textSize = 12f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(withAlpha(palette.danger, 0.10f))
            }
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            isClickable = true
            setOnClickListener { action() }
        }
    }

    private fun closeButton(): View {
        val d = resources.displayMetrics.density
        val size = (38 * d).toInt()
        val container = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            isClickable = true
            contentDescription = "Cerrar"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
            }
            setOnClickListener { onClose() }
        }
        container.addView(IconView(context, IconKind.CLOSE).apply { tint = palette.textSecondary },
            FrameLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt(), Gravity.CENTER))
        return container
    }

    private fun formatTimestamp(millis: Long): String {
        val age = System.currentTimeMillis() - millis
        val minutes = age / 60_000L
        return when {
            minutes < 1 -> "ahora"
            minutes < 60 -> "hace $minutes min"
            minutes < 60 * 24 -> "hace ${minutes / 60} h"
            minutes < 60 * 24 * 7 -> "hace ${minutes / (60 * 24)} d"
            else -> java.text.SimpleDateFormat("dd MMM yyyy · HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(millis))
        }
    }
}
