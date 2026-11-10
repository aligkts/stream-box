package com.alicious.streambox.domain.carsetup

/** Location authorization as the car setup screen sees it. */
enum class LocationStatus { NOT_DETERMINED, GRANTED, DENIED }

/** What a permission row on the car setup screen shows. */
enum class PermissionRow { ALLOW, GRANTED, OPEN_SETTINGS, ASKED }

object CarSetupPolicy {
    /** The screen opens by itself once per install, after onboarding, and never over active playback. */
    fun shouldAutoShow(
        supported: Boolean,
        onboardingCompleted: Boolean,
        alreadyShown: Boolean,
        playbackIdle: Boolean,
    ): Boolean = supported && onboardingCompleted && !alreadyShown && playbackIdle

    fun locationRow(status: LocationStatus): PermissionRow = when (status) {
        LocationStatus.NOT_DETERMINED -> PermissionRow.ALLOW
        LocationStatus.GRANTED -> PermissionRow.GRANTED
        LocationStatus.DENIED -> PermissionRow.OPEN_SETTINGS
    }

    /** iOS cannot report whether local network access was granted, only whether we asked. */
    fun localNetworkRow(asked: Boolean): PermissionRow = if (asked) PermissionRow.ASKED else PermissionRow.ALLOW
}
