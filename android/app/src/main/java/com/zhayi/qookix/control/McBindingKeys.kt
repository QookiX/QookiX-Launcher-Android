package com.zhayi.qookix.control

import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.utils.MCOptionUtils

/**
 * 把 MC 的功能绑定名解析成玩家当前设置的 GLFW 键码。
 *
 * `options.txt` 里同一项有两种历史格式：
 *  - 1.8.9 及更早：`key_key.inventory:18`，数字是 **Linux input code**
 *    （与 FCL 的键码体系一致），需要先经 [ImportedControlKeys.fcl] 换成 GLFW 名；
 *  - 1.13+：`key_key.inventory:key.keyboard.b`，直接查
 *    [ImportedControlKeys.zalithAliases]。
 *
 * 只给内置布局里标了 `binding` 的按钮用；导入的 FCL / ZL2 布局绑的是具体键，
 * 不该被玩家改键影响。
 */
object McBindingKeys {
    /**
     * 内置布局的默认键位（MC Java 原版默认值）：options.txt 缺项或解析失败时兜底，
     * 避免返回 0 后被 ControlButton.dispatchKey 直接吞掉。
     * 这里只写 GLFW 名字，数值统一取自 [ImportedControlKeys.glfw]，不另建键码表。
     */
    private val defaultKeys = mapOf(
        "key.attack" to ControlData.SPECIALBTN_MOUSEPRI,
        "key.use" to ControlData.SPECIALBTN_MOUSESEC,
        "key.pickItem" to ControlData.SPECIALBTN_MOUSEMID,
        "key.forward" to ImportedControlKeys.glfw.getValue("GLFW_KEY_W"),
        "key.left" to ImportedControlKeys.glfw.getValue("GLFW_KEY_A"),
        "key.back" to ImportedControlKeys.glfw.getValue("GLFW_KEY_S"),
        "key.right" to ImportedControlKeys.glfw.getValue("GLFW_KEY_D"),
        "key.jump" to ImportedControlKeys.glfw.getValue("GLFW_KEY_SPACE"),
        "key.sneak" to ImportedControlKeys.glfw.getValue("GLFW_KEY_LEFT_SHIFT"),
        "key.sprint" to ImportedControlKeys.glfw.getValue("GLFW_KEY_LEFT_CONTROL"),
        "key.inventory" to ImportedControlKeys.glfw.getValue("GLFW_KEY_E"),
        "key.chat" to ImportedControlKeys.glfw.getValue("GLFW_KEY_T"),
        "key.command" to ImportedControlKeys.glfw.getValue("GLFW_KEY_SLASH"),
        "key.playerlist" to ImportedControlKeys.glfw.getValue("GLFW_KEY_TAB"),
        "key.drop" to ImportedControlKeys.glfw.getValue("GLFW_KEY_Q"),
        "key.swapOffhand" to ImportedControlKeys.glfw.getValue("GLFW_KEY_F"),
        "key.pause" to ImportedControlKeys.glfw.getValue("GLFW_KEY_ESCAPE"),
        "key.screenshot" to ImportedControlKeys.glfw.getValue("GLFW_KEY_F2"),
        "key.togglePerspective" to ImportedControlKeys.glfw.getValue("GLFW_KEY_F5"),
        "key.fullscreen" to ImportedControlKeys.glfw.getValue("GLFW_KEY_F11"),
        "key.hotbar.1" to ImportedControlKeys.glfw.getValue("GLFW_KEY_1"),
        "key.hotbar.2" to ImportedControlKeys.glfw.getValue("GLFW_KEY_2"),
        "key.hotbar.3" to ImportedControlKeys.glfw.getValue("GLFW_KEY_3"),
        "key.hotbar.4" to ImportedControlKeys.glfw.getValue("GLFW_KEY_4"),
        "key.hotbar.5" to ImportedControlKeys.glfw.getValue("GLFW_KEY_5"),
        "key.hotbar.6" to ImportedControlKeys.glfw.getValue("GLFW_KEY_6"),
        "key.hotbar.7" to ImportedControlKeys.glfw.getValue("GLFW_KEY_7"),
        "key.hotbar.8" to ImportedControlKeys.glfw.getValue("GLFW_KEY_8"),
        "key.hotbar.9" to ImportedControlKeys.glfw.getValue("GLFW_KEY_9")
    )

    /** 返回 0 表示既没有配置也没有已知默认值，调用方应保留硬编码 keycode。 */
    @JvmStatic
    fun resolve(binding: String?): Int {
        if (binding.isNullOrEmpty()) return 0
        val fallback = defaultKeys[binding] ?: 0
        val raw = MCOptionUtils.get("key_$binding")?.trim().orEmpty()
        if (raw.isEmpty()) return fallback

        // 1.8.9 及更早：纯数字（Linux input code）
        raw.toIntOrNull()?.let { code ->
            val glfwName = ImportedControlKeys.fcl[code] ?: return fallback
            return ImportedControlKeys.glfw[glfwName] ?: fallback
        }
        // 1.13+：key.keyboard.b
        return resolveModern(raw).takeIf { it != 0 } ?: fallback
    }

    internal fun resolveModern(raw: String): Int = when (raw) {
        "key.mouse.left" -> ControlData.SPECIALBTN_MOUSEPRI
        "key.mouse.right" -> ControlData.SPECIALBTN_MOUSESEC
        "key.mouse.middle" -> ControlData.SPECIALBTN_MOUSEMID
        else -> ImportedControlKeys.zalithAliases[raw]?.let(ImportedControlKeys.glfw::get) ?: 0
    }
}
