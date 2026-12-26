package dev.kosuke.routeline.support

/** External HTTPS URLs surfaced in Settings -> About. */
object WebLinks {
    const val PRIVACY_POLICY: String = "https://github.com/tinylevers/Routeline-Android/blob/main/PRIVACY.md"
    const val SUPPORT: String = "https://github.com/tinylevers/Routeline-Android/issues"
    const val SOURCE_CODE: String = "https://github.com/tinylevers/Routeline-Android"
    const val OSM_COPYRIGHT: String = "https://www.openstreetmap.org/copyright"

    val all: List<String> = listOf(
        PRIVACY_POLICY,
        SUPPORT,
        SOURCE_CODE,
        OSM_COPYRIGHT,
    )
}
