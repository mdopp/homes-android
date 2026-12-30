package cloud.dopp.homes.widget

import cloud.dopp.homes.R

/**
 * How prominent one offered action is (#113) — and, for [DANGEROUS], how much it
 * costs to hit it by accident.
 */
enum class ActionTone {
    /** The one thing the dialog exists to offer (a confirm's yes). */
    PRIMARY,

    /** An ordinary choice among several. */
    NORMAL,

    /** Folgenschwer: `lock.open` and anything that opens the house (#92). */
    DANGEROUS,
}

/**
 * One offered action in an action dialog. [service] is the only thing that ever
 * leaves the app.
 */
data class ActionItem(
    val labelRes: Int,
    val tone: ActionTone = ActionTone.NORMAL,
    val service: String? = null,
    /** Its sign before the word (owner 2026-12-26: „ich würde auch Icons dazu malen“). */
    val icon: Int = R.drawable.ic_check,
    /** Homes' own word for it, instead of [labelRes]. */
    val wort: String? = null,
    /** What it means, smaller below the word. */
    val unter: Int? = null,
    /** The same in Homes' own words, instead of [unter]; only in a menu. */
    val dazu: String? = null,
)

/** A rendered line of the dialog, in the order it is drawn. */
sealed interface ActionRow {
    /** The warning above the dangerous block — never itself pickable. */
    data class Note(val textRes: Int) : ActionRow

    /** A pickable action; [index] indexes [ActionSheet.items]. */
    data class Pick(val item: ActionItem, val index: Int) : ActionRow

    /** "Abbrechen" — the footer, and by construction always the last row. */
    object Cancel : ActionRow
}

/**
 * The one shape every widget action dialog has (#113).
 *
 * Three dialogs used to sit side by side in the device widget's action screen:
 * a confirm with a positive button, the lock chooser with a list plus a
 * *neutral* button, and a colour palette with a list. Material puts the neutral button far left
 * and negative/positive right, so "Abbrechen" landed in a different place per
 * dialog — reported from the device as dangerous, because muscle memory then
 * hits the wrong thing.
 *
 * Here every dialog is the same object: a title, an optional question, a
 * vertical stack of actions, and **Abbrechen as a fixed footer**. [rows] appends
 * [ActionRow.Cancel] last for every sheet there can ever be, so the safe answer
 * is always in the same spot and no action can occupy it. The dangerous block is
 * kept apart the way #92 demanded — last in the stack, behind its own warning,
 * in the warning colour — but *above* Abbrechen, never in its place.
 *
 * Pure (resource ids only) → the whole arrangement is JVM-testable; only the
 * drawing is a device matter.
 */
data class ActionSheet(
    val items: List<ActionItem>,
    /** Warning shown above the first dangerous item; required when there is one. */
    val noteRes: Int? = null,
    /** The ordinary ones side by side: two short words, one pair (a lock's). */
    val nebeneinander: Boolean = false,
) {
    init {
        val firstDanger = items.indexOfFirst { it.tone == ActionTone.DANGEROUS }
        // Dangerous last, always: the finger that slips lands on an ordinary
        // entry, never on the door.
        require(firstDanger < 0 || items.drop(firstDanger).all { it.tone == ActionTone.DANGEROUS }) {
            "a dangerous action must come after every ordinary one"
        }
        require(firstDanger < 0 || noteRes != null) {
            "a dangerous action must carry its warning"
        }
    }

    /** Does the sheet offer anything that opens the house? */
    val hasDangerous: Boolean get() = items.any { it.tone == ActionTone.DANGEROUS }

    /** Title, question and actions are the caller's; this is the fixed order. */
    val rows: List<ActionRow>
        get() = buildList {
            var noted = false
            items.forEachIndexed { i, item ->
                if (item.tone == ActionTone.DANGEROUS && !noted) {
                    noteRes?.let { add(ActionRow.Note(it)) }
                    noted = true
                }
                add(ActionRow.Pick(item, i))
            }
            add(ActionRow.Cancel)
        }

    /** Where "Abbrechen" sits — the bottom, in every sheet. */
    val cancelIndex: Int get() = rows.lastIndex
}

/**
 * The device widget's action dialogs, assembled in one place (#113).
 */
object ActionSheets {

    /**
     * The server's 403 confirm gate, as a sheet: exactly one action, worded by
     * [ConfirmWording] so the button can never contradict the question (#85).
     * `lock.open` is dangerous wherever it appears, including here.
     */
    fun confirm(verb: ConfirmVerb): ActionSheet {
        val dangerous = verb == ConfirmVerb.UNLATCH
        return ActionSheet(
            items = listOf(
                ActionItem(
                    labelRes = ConfirmWording.positiveRes(verb),
                    tone = if (dangerous) ActionTone.DANGEROUS else ActionTone.PRIMARY,
                    icon = ConfirmWording.iconRes(verb),
                ),
            ),
            noteRes = if (dangerous) R.string.widget_open_door_note else null,
        )
    }

    /**
     * A lock's chooser (#92). What is offered still comes from
     * [LockChooser] — the latch appears only for a lock that advertises one — and
     * the pick is the confirmation, so no second dialog is stacked on top.
     *
     * Only the one that fits [state] is orange; while the state is not known, neither is.
     *
     * "Tür öffnen" is the last entry, marked dangerous and preceded by its
     * warning. It used to be the neutral button, i.e. the far-left slot, which is
     * where other dialogs put nothing at all and where the eye looks for the safe
     * answer.
     */
    fun lock(supportedFeatures: Int?, state: String? = null): ActionSheet {
        val entries = LockChooser.entries(supportedFeatures)
        val passend = state?.let(WidgetActionReceiver::lockToggleService)
        return ActionSheet(
            items = entries.map {
                ActionItem(
                    labelRes = it.labelRes,
                    tone = when {
                        it == LockChoice.OPEN -> ActionTone.DANGEROUS
                        it.service == passend -> ActionTone.PRIMARY
                        else -> ActionTone.NORMAL
                    },
                    service = it.service,
                    icon = ConfirmWording.iconRes(it.verb),
                )
            },
            noteRes = R.string.widget_open_door_note,
            nebeneinander = true,
        )
    }
}
