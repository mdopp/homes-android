package cloud.dopp.homes.widget

import cloud.dopp.homes.R

/**
 * The word and the sign of a [ConfirmVerb]'s button (#85). Kept next to the mapping (and off the Activity) so a
 * JVM test can assert that the button never contradicts the stated direction.
 */
object ConfirmWording {

    /** The sign beside the word: what the device looks like afterwards. */
    fun iconRes(verb: ConfirmVerb): Int = when (verb) {
        ConfirmVerb.LOCK, ConfirmVerb.ARM -> R.drawable.ic_lock_locked
        ConfirmVerb.UNLOCK, ConfirmVerb.DISARM -> R.drawable.ic_lock_unlocked
        ConfirmVerb.UNLATCH -> R.drawable.ic_lock_open
        ConfirmVerb.CLOSE -> R.drawable.ic_garage_closed
        ConfirmVerb.OPEN -> R.drawable.ic_garage_open
        ConfirmVerb.TOGGLE, ConfirmVerb.NEUTRAL -> R.drawable.ic_switch
    }

    /** Label of the confirming button. */
    fun positiveRes(verb: ConfirmVerb): Int = when (verb) {
        ConfirmVerb.LOCK -> R.string.widget_confirm_lock
        ConfirmVerb.UNLOCK -> R.string.widget_confirm_unlock
        ConfirmVerb.UNLATCH -> R.string.widget_confirm_unlatch
        ConfirmVerb.CLOSE -> R.string.widget_confirm_close
        ConfirmVerb.OPEN -> R.string.widget_confirm_open
        ConfirmVerb.ARM -> R.string.widget_confirm_arm
        ConfirmVerb.DISARM -> R.string.widget_confirm_disarm
        ConfirmVerb.TOGGLE -> R.string.widget_confirm_toggle
        ConfirmVerb.NEUTRAL -> R.string.widget_confirm_neutral
    }
}
