package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * A sheet from below, open at once as tall as it is. What scrolls in it is a NestedScrollView or a RecyclerView: the sheet
 * takes a plain ScrollView's way up for being swiped away (field report 2026-12-28: „kann ich nach unten aber nicht nach
 * oben scrollen“). scripts/einmal.py holds both.
 */
class UntenBlatt(ctx: Context) : BottomSheetDialog(ctx, R.style.Theme_Homes_Sheet) {
    init {
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
    }
}
