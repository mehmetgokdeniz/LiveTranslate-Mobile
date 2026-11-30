package com.livetranslate.mobile.ui.navigation

object AppRoutes {
    const val PERMISSIONS: String = "onboarding/permissions"
    const val LOGIN: String = "auth/login"
    const val REGISTER: String = "auth/register"
    const val HOME: String = "home"
    const val HISTORY: String = "history"
    const val HISTORY_DETAIL: String = "history/detail/{sessionId}"
    const val LIBRARY: String = "library"
    const val GLOSSARY_EDITOR: String = "library/glossary/{glossaryId}"
    const val SETTINGS: String = "settings"
    const val SELF_HOSTED: String = "settings/self-hosted"
    const val OVERLAY_STYLE: String = "settings/overlay-style"
    const val QUOTA_LEDGER: String = "settings/quota-ledger"

    const val NEW_GLOSSARY_SENTINEL: String = "new"

    fun historyDetail(sessionId: String): String = "history/detail/$sessionId"

    fun glossaryEditor(glossaryId: String?): String = "library/glossary/${glossaryId ?: NEW_GLOSSARY_SENTINEL}"
}
