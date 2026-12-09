package com.desklink.app.domain.model

/**
 * Windows virtual-key codes used by the relay's input protocol.
 */
object VirtualKeys {
    const val BACKSPACE = 8
    const val TAB = 9
    const val ENTER = 13
    const val SHIFT = 16
    const val CONTROL = 17
    const val ALT = 18
    const val ESCAPE = 27
    const val PAGE_UP = 33
    const val PAGE_DOWN = 34
    const val END = 35
    const val HOME = 36
    const val LEFT = 37
    const val UP = 38
    const val RIGHT = 39
    const val DOWN = 40
    const val INSERT = 45
    const val DELETE = 46
    const val WIN = 91
    const val F5 = 116
    const val PRINT_SCREEN = 44
}

data class ModifierKey(val label: String, val vk: Int)

object RemoteKeys {
    val modifiers = listOf(
        ModifierKey("Ctrl", VirtualKeys.CONTROL),
        ModifierKey("Alt", VirtualKeys.ALT),
        ModifierKey("Shift", VirtualKeys.SHIFT),
        ModifierKey("Win", VirtualKeys.WIN)
    )

    val navigation = listOf(
        ModifierKey("Esc", VirtualKeys.ESCAPE),
        ModifierKey("Tab", VirtualKeys.TAB),
        ModifierKey("Enter", VirtualKeys.ENTER),
        ModifierKey("Bksp", VirtualKeys.BACKSPACE)
    )

    val arrows = listOf(
        ModifierKey("←", VirtualKeys.LEFT),
        ModifierKey("↑", VirtualKeys.UP),
        ModifierKey("↓", VirtualKeys.DOWN),
        ModifierKey("→", VirtualKeys.RIGHT)
    )

    val editing = listOf(
        ModifierKey("Home", VirtualKeys.HOME),
        ModifierKey("End", VirtualKeys.END),
        ModifierKey("PgUp", VirtualKeys.PAGE_UP),
        ModifierKey("PgDn", VirtualKeys.PAGE_DOWN),
        ModifierKey("Delete", VirtualKeys.DELETE),
        ModifierKey("F5", VirtualKeys.F5)
    )
}
