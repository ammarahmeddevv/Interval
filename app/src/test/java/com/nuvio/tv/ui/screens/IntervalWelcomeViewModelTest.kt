package com.nuvio.tv.ui.screens

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ExperienceModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.UserProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class IntervalWelcomeViewModelTest {
    private val first = UserProfile(id = 1, name = "Mira", avatarColorHex = "#E53935")
    private val profiles = mockk<ProfileManager>(relaxed = true) {
        every { profiles } returns MutableStateFlow(listOf(first))
    }

    private fun subject(mode: ExperienceMode?, layoutChosen: Boolean) = IntervalWelcomeViewModel(
        profiles,
        mockk(relaxed = true) { every { this@mockk.mode } returns flowOf(mode) },
        mockk(relaxed = true) { every { hasChosenLayout } returns flowOf(layoutChosen) }
    )

    @Test
    fun `an unchanged or blank name writes nothing`() = runTest {
        val vm = subject(null, false)
        vm.saveFirstProfile("  Mira ", "#E53935")
        vm.saveFirstProfile("   ", "#E53935")
        coVerify(exactly = 0) { profiles.updateProfile(any()) }
        coEvery { profiles.updateProfile(any()) } returns true
        vm.saveFirstProfile("Sana", "#1E88E5")
        coVerify { profiles.updateProfile(first.copy(name = "Sana", avatarColorHex = "#1E88E5")) }
    }

    @Test
    fun `finishing a second time keeps the chosen mode and layout`() = runTest {
        val modes = mockk<ExperienceModeDataStore>(relaxed = true) { every { mode } returns flowOf(ExperienceMode.ESSENTIAL) }
        val layouts = mockk<LayoutPreferenceDataStore>(relaxed = true) { every { hasChosenLayout } returns flowOf(true) }
        IntervalWelcomeViewModel(profiles, modes, layouts).finish()
        coVerify(exactly = 0) { modes.setMode(any()) }
        coVerify(exactly = 0) { layouts.setLayout(any()) }

        val freshModes = mockk<ExperienceModeDataStore>(relaxed = true) { every { mode } returns flowOf(null) }
        val freshLayouts = mockk<LayoutPreferenceDataStore>(relaxed = true) { every { hasChosenLayout } returns flowOf(false) }
        IntervalWelcomeViewModel(profiles, freshModes, freshLayouts).finish()
        coVerify { freshModes.setMode(ExperienceMode.ADVANCED) }
        coVerify { freshLayouts.setLayout(HomeLayout.MODERN) }
        coVerify { freshModes.setAddonSetupSkipped(true) }
    }
}
