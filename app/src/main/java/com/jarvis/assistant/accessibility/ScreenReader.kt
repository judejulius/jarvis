package com.jarvis.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** A numbered snapshot of what's on screen. Element ids are only valid until the next snapshot. */
class ScreenSnapshot(
    val text: String,
    val elements: Map<Int, AccessibilityNodeInfo>,
    val foregroundPackage: String?,
    val windowId: Int? = null,
)

object ScreenReader {
    private const val MAX_ELEMENTS = 300
    private const val MAX_TEXT = 100

    /** [maxElements] caps how many elements are listed. Small local models get a shorter list to keep prompts short. */
    fun capture(service: AccessibilityService, maxElements: Int = MAX_ELEMENTS): ScreenSnapshot {
        val elements = LinkedHashMap<Int, AccessibilityNodeInfo>()
        val out = StringBuilder()
        // Every window, top first, as in the first versions: the app, and also the keyboard, permission prompts,
        // "Open with" sheets and the notification shade, which are separate windows. Reading only the app window left
        // phone control blind to them. Marcos's own windows are skipped, and so is any window with a password field.
        val windows = runCatching { service.windows }.getOrDefault(emptyList()).sortedByDescending { it.layer }
        val roots = windows.mapNotNull { w ->
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return@mapNotNull null
            val root = w.root ?: return@mapNotNull null
            if (root.packageName?.toString() == service.packageName) return@mapNotNull null
            Triple(w, root, containsSensitiveContent(root))
        }
        val app = roots.firstOrNull { it.first.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.first.isActive }
            ?: roots.firstOrNull { it.first.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val foreground = app?.second?.packageName?.toString()
        if (roots.isEmpty()) return ScreenSnapshot("No window is open yet. Wait a moment and look again.", elements, null)

        val screen = Rect().also { service.resources.displayMetrics.let { m -> it.set(0, 0, m.widthPixels, m.heightPixels) } }
        out.append("Screen size: ${screen.width()}x${screen.height()}. Foreground app: ${foreground ?: "unknown"}\n")
        for ((w, root, private) in roots) {
            out.append("-- ${windowType(w.type)} window: ${w.title ?: root.packageName} --\n")
            if (private) { out.append("(private: this window has a password field, so its contents are not shown)\n"); continue }
            walk(root, 0, elements, out, screen, maxElements)
        }
        if (elements.size >= maxElements) out.append("(more elements not shown; scroll or use look_at_screen)\n")
        return ScreenSnapshot(out.toString(), elements, foreground, app?.first?.id)
    }

    private fun windowType(type: Int) = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "App"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "Keyboard"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "System"
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "Divider"
        else -> "Overlay"
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        elements: MutableMap<Int, AccessibilityNodeInfo>,
        out: StringBuilder,
        screen: Rect,
        maxElements: Int,
    ) {
        if (depth >= 60 || elements.size >= maxElements || !node.isVisibleToUser || sensitive(node)) return
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (!Rect.intersects(bounds, screen)) return

        val text = node.text?.toString()?.clean()
        val desc = node.contentDescription?.toString()?.clean()
        val hint = node.hintText?.toString()?.clean()
        val interesting = node.isClickable || node.isLongClickable || node.isEditable || node.isScrollable ||
            node.isCheckable || !text.isNullOrBlank() || !desc.isNullOrBlank()

        var childDepth = depth
        if (interesting) {
            val id = elements.size + 1
            elements[id] = node
            val flags = buildList {
                if (node.isClickable) add("click")
                if (node.isLongClickable) add("longclick")
                if (node.isEditable) add("edit")
                if (node.isScrollable) add("scroll")
                if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                if (node.isSelected) add("selected")
                if (node.isFocused) add("focused")
                if (!node.isEnabled) add("disabled")
            }
            out.append("  ".repeat(depth.coerceAtMost(8)))
            out.append("[$id] ").append(node.className?.toString()?.substringAfterLast('.') ?: "View")
            if (!text.isNullOrBlank()) out.append(" \"").append(text).append('"')
            if (!desc.isNullOrBlank() && desc != text) out.append(" desc=\"").append(desc).append('"')
            if (!hint.isNullOrBlank() && hint != text) out.append(" hint=\"").append(hint).append('"')
            node.viewIdResourceName?.substringAfter(":id/")?.let { out.append(" id=").append(it) }
            if (flags.isNotEmpty()) out.append(" {").append(flags.joinToString(",")).append('}')
            out.append(" @(").append(bounds.centerX()).append(',').append(bounds.centerY()).append(")\n")
            childDepth = depth + 1
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walk(child, childDepth, elements, out, screen, maxElements)
        }
    }

    private fun String.clean() = replace('\n', ' ').trim().let { if (it.length > MAX_TEXT) it.take(MAX_TEXT) + "…" else it }

    private fun sensitive(node: AccessibilityNodeInfo): Boolean {
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        val passwordInput = when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        return node.isPassword || passwordInput || (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)
    }

    /**
     * A window with a password field is withheld whole, because a parent may repeat a child's text. Large screens (a
     * YouTube feed has well over a thousand views) used to be withheld too, which left phone control blind in them; now
     * only the first [MAX_INSPECTED] views are inspected, and password fields beyond them are still skipped by [walk].
     */
    internal fun containsSensitiveContent(root: AccessibilityNodeInfo): Boolean {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty() && visited < MAX_INSPECTED) {
            val node = pending.removeLast()
            visited++
            if (sensitive(node)) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let(pending::add)
        }
        return false
    }

    private const val MAX_INSPECTED = 4000
}
