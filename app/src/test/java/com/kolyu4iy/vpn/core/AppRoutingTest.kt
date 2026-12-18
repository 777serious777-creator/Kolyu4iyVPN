package com.kolyu4iy.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRoutingTest {

    // ---------------------------------------------------------------- ServiceCatalog

    @Test
    fun normalizeIdsKeepsCatalogOrderAndDropsUnknown() {
        val ids = ServiceCatalog.normalizeIds(listOf("telegram", "nonsense", "youtube", "youtube"))
        assertEquals(listOf("youtube", "telegram"), ids.toList())
    }

    // ---------------------------------------------------------------- AppRouting.plan

    @Test
    fun planAllCarriesWholeInternet() {
        val plan = AppRouting.plan(
            mode = AppRoutingMode.ALL,
            selectedServiceIds = emptySet(),
            isInstalled = { false },
            ownPackage = null,
        )
        assertFalse(plan.restrictsApps)
        assertEquals(emptyList<String>(), plan.includedPackages)
        assertEquals("Весь интернет", plan.summary)
    }

    @Test
    fun planSelectedResolvesOnlyInstalledPackages() {
        val plan = AppRouting.plan(
            mode = AppRoutingMode.SELECTED,
            selectedServiceIds = setOf("youtube"),
            isInstalled = { pkg -> pkg == "com.google.android.youtube" },
            ownPackage = null,
        )
        assertTrue(plan.restrictsApps)
        assertEquals(listOf("com.google.android.youtube"), plan.includedPackages)
        assertEquals(1, plan.installedServices)
        assertEquals(1, plan.installedApps)
        assertTrue(plan.summary.contains("1 серв."))
    }

    @Test
    fun planAddsOwnPackageWhenRestricted() {
        val plan = AppRouting.plan(
            mode = AppRoutingMode.SELECTED,
            selectedServiceIds = setOf("youtube"),
            isInstalled = { true },
            ownPackage = "com.kolyu4iy.vpn",
        )
        assertTrue(plan.includedPackages.contains("com.kolyu4iy.vpn"))
        assertTrue(plan.includedPackages.contains("com.google.android.youtube"))
    }

    @Test
    fun planWithoutInstalledServicesCarriesWholeInternet() {
        val plan = AppRouting.plan(
            mode = AppRoutingMode.SELECTED,
            selectedServiceIds = setOf("youtube"),
            isInstalled = { false },
            ownPackage = null,
        )
        assertFalse(plan.restrictsApps)
        assertEquals("Весь интернет — выбранные сервисы не найдены на телефоне", plan.summary)
    }

    // ---------------------------------------------------------------- AppRouting.isValidPackage / inject

    @Test
    fun isValidPackageAcceptsRealNamesAndRejectsGarbage() {
        assertTrue(AppRouting.isValidPackage("com.google.android.youtube"))
        assertTrue(AppRouting.isValidPackage("a.b"))
        assertFalse(AppRouting.isValidPackage("not a package"))
        assertFalse(AppRouting.isValidPackage("foo"))
        assertFalse(AppRouting.isValidPackage(""))
        assertFalse(AppRouting.isValidPackage("1.2.3.4"))
    }

    @Test
    fun injectAddsIncludedApplicationsInsideInterface() {
        val config = "[Interface]\nPrivateKey = AAAA\n[Peer]\nEndpoint = 1.2.3.4:2408\n"
        val out = AppRouting.injectIncludedApplications(config, listOf("com.google.android.youtube"))
        assertTrue(out.contains("IncludedApplications = com.google.android.youtube"))
    }

    @Test
    fun injectReplacesExistingApplicationLists() {
        val config = buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = AAAA")
            appendLine("IncludedApplications = com.old.app")
            appendLine("ExcludedApplications = com.removed.app")
            appendLine("[Peer]")
            appendLine("Endpoint = 1.2.3.4:2408")
        }
        val out = AppRouting.injectIncludedApplications(config, listOf("com.google.android.youtube", "bad pkg"))
        assertFalse(out.contains("com.old.app"))
        assertFalse(out.contains("com.removed.app"))
        assertFalse(out.contains("bad pkg"))
        assertTrue(out.contains("IncludedApplications = com.google.android.youtube"))
    }

    @Test
    fun injectWithoutPackagesLeavesConfigUnchanged() {
        val config = "[Interface]\nPrivateKey = AAAA\n"
        assertEquals(config, AppRouting.injectIncludedApplications(config, emptyList()))
    }
}
