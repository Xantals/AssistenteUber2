package com.assistentedecorridas.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.assistentedecorridas.app.service.MonitorCoordinator

/**
 * Serviço de Acessibilidade estritamente SOMENTE LEITURA para o pacote com.ubercab.driver.
 * Nunca executa cliques, gestos ou interações com os botões do Uber Driver.
 */
class RideAccessibilityService : AccessibilityService() {

    companion object {
        const val UBER_DRIVER_PACKAGE = "com.ubercab.driver"

        @Volatile
        var isConnected: Boolean = false
            private set
    }

    private var lastExtractMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        MonitorCoordinator.onAccessibilityConnectionChanged(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != UBER_DRIVER_PACKAGE) return
        if (!MonitorCoordinator.shouldProcessAccessibilityEvents()) return

        val now = System.currentTimeMillis()
        if (now - lastExtractMs < 350L) return
        lastExtractMs = now

        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != UBER_DRIVER_PACKAGE) return
            val lines = mutableListOf<String>()
            collectVisibleText(root, lines)
            if (lines.isNotEmpty()) {
                MonitorCoordinator.onAccessibilityTextSnapshot(lines.joinToString("\n"))
            }
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null || !node.isVisibleToUser) return

        val text = node.text?.toString()?.trim()
        if (!text.isNullOrBlank()) {
            out.add(text)
        } else {
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrBlank() && desc.length <= 140) {
                out.add(desc)
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                collectVisibleText(child, out)
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    override fun onInterrupt() {
        MonitorCoordinator.reportDiagnostic("Accessibility", "Serviço de acessibilidade interrompido pelo sistema.", isError = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        isConnected = false
        MonitorCoordinator.onAccessibilityConnectionChanged(false)
    }
}
