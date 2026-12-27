package cloud.dopp.homes.notizen

import android.content.Context
import androidx.core.content.edit
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.NotizJson
import org.json.JSONObject

/** What was written and not saved, by the note's name (none: a new one): kept on the phone until it is saved. */
class Entwurf(val titel: String, val text: String, val themen: String, val stand: String) {
    companion object {
        private const val PREFS = "homes_notizen"

        private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun lies(ctx: Context, name: String?): Entwurf? = HomesHttp.json(p(ctx).getString(name.orEmpty(), null))
            ?.let { Entwurf(it.optString(BlattJson.TITEL), it.optString(BlattJson.TEXT), it.optString(NotizJson.TAGS), it.optString(NotizJson.STAND)) }

        fun merke(ctx: Context, name: String?, e: Entwurf?) = p(ctx).edit {
            if (e == null) remove(name.orEmpty())
            else putString(name.orEmpty(), JSONObject().put(BlattJson.TITEL, e.titel).put(BlattJson.TEXT, e.text).put(NotizJson.TAGS, e.themen).put(NotizJson.STAND, e.stand).toString())
        }

        /** Another person may hold the phone now. */
        fun leeren(ctx: Context) = p(ctx).edit { clear() }
    }
}
