package dev.kosuke.routeline.support

/** External HTTPS URLs surfaced in Settings -> About. */
object WebLinks {
    const val PRIVACY_POLICY: String = "https://tinylevers.pages.dev/routeline/privacy/"
    const val SUPPORT: String = "https://tinylevers.pages.dev/routeline/support/"
    const val SOURCE_CODE: String = "https://github.com/tinylevers/Routeline"
    const val OSM_COPYRIGHT: String = "https://www.openstreetmap.org/copyright"

    val all: List<String> = listOf(
        PRIVACY_POLICY,
        SUPPORT,
        SOURCE_CODE,
        OSM_COPYRIGHT,
    )
}
