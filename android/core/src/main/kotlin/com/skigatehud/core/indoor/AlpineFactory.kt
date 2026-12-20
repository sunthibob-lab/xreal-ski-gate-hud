package com.skigatehud.core.indoor

/**
 * What the app knows about The Alpine Factory (indoor ski and snowboard school with revolving
 * slopes, Arden Hills, Minnesota) and what it deliberately does not do. Facts are from public
 * sources listed in docs/ALPINE_FACTORY.md; the facility's own rules and staff always come first.
 */
object AlpineFactory {
    const val NAME = "The Alpine Factory"
    const val PLACE = "Arden Hills, Minnesota"
    const val WEBSITE = "https://thealpinefactory.com/"

    /** The rule the whole mode is built around (facility website, terms and conditions). */
    const val DEVICE_RULE = "The Alpine Factory prohibits cell phones, headphones and other electronic devices while skiing or snowboarding on the slopes."

    /** Shown on every Alpine Factory screen. */
    const val USE_BEFORE_AFTER = "Use this app only before or after a session, where staff allow devices, never on the slope."

    /** Public facts used for the dashboard's "About the facility" card. */
    val FACTS = listOf(
        "Two indoor revolving (infinite) slopes, up to 3 people on each at a time.",
        "Speed and pitch are adjustable; a mirror at the bottom shows your movements.",
        "An instructor supervises at all times and can adjust and stop the slopes.",
        "Lessons by appointment only. Check in at the front counter; a signed release must be on file.",
        "Enter the slope area only when your lesson starts and your instructor directs you; spectators stay in the viewing area.",
    )

    /**
     * Equipment integration status: **none**. No public documentation of a data interface for the
     * facility's slopes or their manufacturer was found, and the app never connects to, controls or
     * changes facility equipment. An integration would need the facility's permission, the
     * manufacturer's support, a documented interface and explicit authorisation.
     */
    enum class Integration(val label: String) {
        NONE("No equipment integration: no documented, authorised interface found"),
    }

    val INTEGRATION = Integration.NONE

    /** Conditions that would all have to be true before any integration is considered. */
    val INTEGRATION_CONDITIONS = listOf(
        "The facility permits it",
        "The slope manufacturer supports it",
        "The interface is publicly documented",
        "The facility explicitly authorises access",
    )
}
