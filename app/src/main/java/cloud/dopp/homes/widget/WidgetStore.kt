package cloud.dopp.homes.widget

import android.content.Context

/**
 * What the widgets keep per instance (the device widget's device) and across
 * them (the app-icon menu's household).
 */
object WidgetStore {
    private const val PREFS = "homes_widgets"

    private fun p(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bind device widget [id] to [entityId], with what it needs to draw before the first read. */
    fun bind(ctx: Context, id: Int, entityId: String, name: String, domain: String, deviceClass: String?) {
        p(ctx).edit()
            .putString("e_$id", entityId)
            .putString("n_$id", name)
            .putString("d_$id", domain)
            .putString("c_$id", deviceClass ?: "")
            .apply()
    }

    fun entityId(ctx: Context, id: Int): String? = p(ctx).getString("e_$id", null)
    fun name(ctx: Context, id: Int): String = p(ctx).getString("n_$id", "") ?: ""
    fun domain(ctx: Context, id: Int): String = p(ctx).getString("d_$id", "") ?: ""
    fun deviceClass(ctx: Context, id: Int): String? = p(ctx).getString("c_$id", "")?.ifBlank { null }

    fun unbind(ctx: Context, id: Int) {
        p(ctx).edit().remove("e_$id").remove("n_$id").remove("d_$id").remove("c_$id").apply()
    }

    // --- the garage shortcut's devices (#100) --------------------------------

    /** Last-seen household catalogue, where the garage shortcut looks — see [ShortcutCatalog]. */
    fun shortcutCatalog(ctx: Context): List<ShortcutDevice> =
        ShortcutCatalog.decode(p(ctx).getString(KEY_SHORTCUT_CATALOG, null))

    fun setShortcutCatalog(ctx: Context, devices: List<ShortcutDevice>) {
        p(ctx).edit()
            .putString(KEY_SHORTCUT_CATALOG, ShortcutCatalog.encode(devices))
            .putLong(KEY_SHORTCUT_CATALOG_AT, System.currentTimeMillis())
            .apply()
    }

    /**
     * Is the cached catalogue recent enough to publish from without asking the
     * server? The menu is republished on every widget change and every visit to
     * the hub, and a household roster changes in days, not minutes — refetching
     * each time would spend a request on an answer we already have.
     */
    fun shortcutCatalogFresh(ctx: Context): Boolean {
        if (p(ctx).getString(KEY_SHORTCUT_CATALOG, null).isNullOrBlank()) return false
        val at = p(ctx).getLong(KEY_SHORTCUT_CATALOG_AT, 0L)
        return System.currentTimeMillis() - at in 0..SHORTCUT_CATALOG_TTL_MS
    }

    private const val KEY_SHORTCUT_CATALOG = "shortcut_catalog_json"
    private const val KEY_SHORTCUT_CATALOG_AT = "shortcut_catalog_at"

    /** How long a cached catalogue is published from before it is refetched. */
    private const val SHORTCUT_CATALOG_TTL_MS = 6 * 60 * 60 * 1000L
}
