package com.myuntis.app

import com.myuntis.app.domain.model.SavedAccount
import com.myuntis.app.ui.screens.login.StartupDestination
import com.myuntis.app.ui.screens.login.resolveStartupAction
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupSessionTest {

    private fun account(index: Int) = SavedAccount(
        id = SavedAccount.makeId("server$index.webuntis.com", "user$index"),
        displayName = "Schüler $index",
        className = "10A",
        schoolName = "Schule $index",
        username = "user$index",
        password = "secret$index",
        school = "school$index",
        server = "server$index.webuntis.com"
    )

    private val threeAccounts = listOf(account(1), account(2), account(3))

    @Test
    fun staysLoggedInToActiveAccountEvenWithThreeSavedAccounts() {
        val active = threeAccounts[1]
        val dest = resolveStartupAction(
            intent = "",
            accounts = threeAccounts,
            activeAccountId = active.id,
            isLoggedIn = true,
            hasSessionId = true
        )
        assertEquals(StartupDestination.OPEN_MAIN_DIRECTLY, dest)
    }

    @Test
    fun autoLoginsActiveAccountWhenThreeAccountsAndSessionMissing() {
        val active = threeAccounts[2]
        val dest = resolveStartupAction(
            intent = "",
            accounts = threeAccounts,
            activeAccountId = active.id,
            isLoggedIn = true,
            hasSessionId = false
        )
        assertEquals(StartupDestination.AUTO_LOGIN_ACTIVE_ACCOUNT, dest)
    }

    @Test
    fun showsPickerOnlyWhenExplicitlySwitchingOrLoggedOutWithMultipleAccounts() {
        assertEquals(
            StartupDestination.SHOW_ACCOUNT_PICKER,
            resolveStartupAction(
                intent = "switch",
                accounts = threeAccounts,
                activeAccountId = threeAccounts[0].id,
                isLoggedIn = true,
                hasSessionId = true
            )
        )
        assertEquals(
            StartupDestination.SHOW_ACCOUNT_PICKER,
            resolveStartupAction(
                intent = "",
                accounts = threeAccounts,
                activeAccountId = null,
                isLoggedIn = false,
                hasSessionId = false
            )
        )
    }

    @Test
    fun showsAddFormOnAddIntent() {
        assertEquals(
            StartupDestination.SHOW_ADD_ACCOUNT_FORM,
            resolveStartupAction(
                intent = "add",
                accounts = threeAccounts,
                activeAccountId = threeAccounts[0].id,
                isLoggedIn = true,
                hasSessionId = true
            )
        )
    }

    @Test
    fun singleAccountAutoLoginsWhenNotYetLoggedInAndOpensDirectlyWhenLoggedIn() {
        val single = listOf(account(1))
        assertEquals(
            StartupDestination.AUTO_LOGIN_SINGLE_ACCOUNT,
            resolveStartupAction(
                intent = "",
                accounts = single,
                activeAccountId = null,
                isLoggedIn = false,
                hasSessionId = false
            )
        )
        assertEquals(
            StartupDestination.OPEN_MAIN_DIRECTLY,
            resolveStartupAction(
                intent = "",
                accounts = single,
                activeAccountId = single[0].id,
                isLoggedIn = true,
                hasSessionId = true
            )
        )
    }
}
