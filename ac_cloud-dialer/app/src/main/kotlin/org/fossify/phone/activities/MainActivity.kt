package org.fossify.phone.activities

import org.fossify.phone.configs.DialerConfigsActivity
import org.fossify.phone.sim.SimsNavState
import org.fossify.phone.sim.SimsOverviewPage
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import org.fossify.phone.configs.DialerConfigsScreen
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import com.diegonmarcos.superapp.devtools.PageLink
import org.fossify.phone.fleet.DialerUnreadReport
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.navEntry
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import com.google.android.material.snackbar.Snackbar
import org.fossify.commons.dialogs.ChangeViewTypeDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.BuildConfig
import org.fossify.phone.R
import org.fossify.phone.adapters.ViewPagerAdapter
import org.fossify.phone.databinding.ActivityMainBinding
import org.fossify.phone.dialogs.ChangeSortingDialog
import org.fossify.phone.dialogs.FilterContactSourcesDialog
import org.fossify.phone.extensions.clearMissedCalls
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.startCallWithProviderChooser
import org.fossify.phone.extensions.handleFullScreenNotificationsPermission
import org.fossify.phone.extensions.launchCreateNewContactIntent
import org.fossify.phone.fragments.ContactsFragment
import org.fossify.phone.fragments.HomeFragment
import org.fossify.phone.fragments.FavoritesFragment
import org.fossify.phone.fragments.MyViewPagerFragment
import org.fossify.phone.fragments.RecentsFragment
import org.fossify.phone.fragments.SmsFragment
import org.fossify.phone.nav.ChromeScrollHooks
import org.fossify.phone.nav.DialerNav
import org.fossify.phone.helpers.HOME_TAB_INDEX
import org.fossify.phone.helpers.OPEN_DIAL_PAD_AT_LAUNCH
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.helpers.visibleDialerTabs
import org.fossify.phone.models.Events
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

/**
 * Cloud Dialer's main screen on the shared nav pattern (#1164): the first row (Profile top-right opens Cloud Account), the
 * bottom nav (sections from build.json::ui), the page background and the scroll-collapse are the shared libs'
 * ([NavBarTopFirstRowScaffold] around [NavBarBottomHost]); the Fossify View pages (search menu, pager, dialpad button) are hosted
 * inside it and their scroll feeds the one collapse connection ([ChromeScrollHooks]).
 */
private const val CONFIGS = "configs"

class MainActivity : SimpleActivity() {

    // #1760 read only: the chrome hooks need to know the finger drags down the screen (ChromeScrollHooks.countsAsOffsetScroll)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        ChromeScrollHooks.onTouch(ev.actionMasked, ev.rawY)
        return super.dispatchTouchEvent(ev)
    }

    override var isSearchBarEnabled = true

    /** The section the pager shows, and the sections whose page is on screen (Settings > Manage shown tabs). */
    private val selectedSection = mutableStateOf("")
    /** #2484 the open page of Settings > Apps Configs ("" = its first), null while Configs is closed; [configsHighlight] is #2102's. */
    private val configsPage = mutableStateOf<String?>(null)
    private var configsHighlight = emptySet<String>()
    private val shownSections = mutableStateOf<List<String>>(emptyList())

    /** The shared chrome's collapse connection, set by the composition; the View pages' scroll ends in it. */
    @Volatile private var collapseTarget: BottomNavCollapse? = null

    private val binding by viewBinding(ActivityMainBinding::inflate)

    private var launchedDialer = false
    private var storedShowTabs = 0
    private var storedFontSize = 0
    private var storedStartNameWithSurname = false
    var cachedContacts = ArrayList<Contact>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // #868 the window every app of the fleet wears (edge-to-edge, transparent bars), then the layout.
        FleetChrome.apply(this)
        setContent { DialerShell() }
        appLaunched(BuildConfig.APPLICATION_ID)
        // #2102 the Dialer asks for every permission itself: first start and after an update that adds one
        if (savedInstanceState == null) org.fossify.phone.perms.DialerAsk.maybeShow(this)
        // #2032 the SuperApp's Data Usage page links Configs > Usage / > SIM: its launch carries the Configs page to open.
        if (savedInstanceState == null) openLinkedConfigs(intent)
        savedInstanceState?.getString(DialerConfigsActivity.EXTRA_PAGE)?.let { configsPage.value = it }
        if (savedInstanceState == null) openPageLink(PageLink.consume(intent))
        org.fossify.phone.updater.Updater.start(this)
        setupOptionsMenu()
        refreshMenuItems()
        setupEdgeToEdge(padBottomImeAndSystem = emptyList())

        EventBus.getDefault().register(this)
        launchedDialer = savedInstanceState?.getBoolean(OPEN_DIAL_PAD_AT_LAUNCH) ?: false

        if (isDefaultDialer()) {
            checkContactPermissions()

            if (!config.wasOverlaySnackbarConfirmed && !Settings.canDrawOverlays(this)) {
                val snackbar = Snackbar.make(
                    binding.mainHolder,
                    R.string.allow_displaying_over_other_apps,
                    Snackbar.LENGTH_INDEFINITE
                ).setAction(R.string.ok) {
                    config.wasOverlaySnackbarConfirmed = true
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                }

                snackbar.setBackgroundTint(getProperBackgroundColor().darkenColor())
                snackbar.setTextColor(getProperTextColor())
                snackbar.setActionTextColor(getProperTextColor())
                snackbar.show()
            }

            handleFullScreenNotificationsPermission { granted ->
                if (!granted) {
                    toast(org.fossify.commons.R.string.notifications_disabled)
                }
            }
        } else {
            launchSetDefaultDialerIntent()
        }

        if (isQPlus() && (config.blockUnknownNumbers || config.blockHiddenNumbers)) {
            setDefaultCallerIdApp()
        }

        setupTabs()
        Contact.sorting = config.sorting
    }

    override fun onResume() {
        super.onResume()
        if (storedShowTabs != config.showTabs) {
            config.lastUsedViewPagerPage = 0
            System.exit(0)
            return
        }

        updateMenuColors()
        val properPrimaryColor = getProperPrimaryColor()
        val dialpadIcon = resources.getColoredDrawableWithColor(R.drawable.ic_dialpad_vector, properPrimaryColor.getContrastColor())
        binding.mainDialpadButton.setImageDrawable(dialpadIcon)

        updateTextColors(binding.mainHolder)

        getAllFragments().forEach {
            it?.setupColors(getProperTextColor(), getProperPrimaryColor(), getProperPrimaryColor())
        }

        val configStartNameWithSurname = config.startNameWithSurname
        if (storedStartNameWithSurname != configStartNameWithSurname) {
            getContactsFragment()?.startNameWithSurnameChanged(configStartNameWithSurname)
            getFavoritesFragment()?.startNameWithSurnameChanged(configStartNameWithSurname)
            storedStartNameWithSurname = config.startNameWithSurname
        }

        if (!binding.mainMenu.isSearchOpen) {
            refreshItems()
        }

        val configFontSize = config.fontSize
        if (storedFontSize != configFontSize) {
            getAllFragments().forEach {
                it?.fontSizeChanged()
            }
        }

        checkShortcuts()
        Handler().postDelayed({
            getRecentsFragment()?.refreshItems()
        }, 2000)
    }

    override fun onPause() {
        super.onPause()
        storedShowTabs = config.showTabs
        storedStartNameWithSurname = config.startNameWithSurname
        config.lastUsedViewPagerPage = binding.viewPager.currentItem
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        // we don't really care about the result, the app can work without being the default Dialer too
        if (requestCode == REQUEST_CODE_SET_DEFAULT_DIALER) {
            checkContactPermissions()
        } else if (requestCode == REQUEST_CODE_SET_DEFAULT_CALLER_ID && resultCode != Activity.RESULT_OK) {
            toast(R.string.must_make_default_caller_id_app, length = Toast.LENGTH_LONG)
            baseConfig.blockUnknownNumbers = false
            baseConfig.blockHiddenNumbers = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OPEN_DIAL_PAD_AT_LAUNCH, launchedDialer)
        configsPage.value?.let { outState.putString(DialerConfigsActivity.EXTRA_PAGE, it) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshItems()
    }

    override fun onBackPressedCompat(): Boolean {
        return if (configsPage.value != null) {
            configsPage.value = null
            true
        } else if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else if (selectedSection.value == DialerNav.SIMS && SimsNavState.selected != null) {
            // #1528 back from one SIM's sub-page returns to the SIM list.
            SimsNavState.selected = null
            true
        } else if (selectedSection.value in DialerNav.NON_PAGER) {
            // #1415 back from the SIMs tab returns to the pager's page.
            selectedSection.value = visibleTabs().getOrNull(binding.viewPager.currentItem)?.sectionId.orEmpty()
            true
        } else {
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        EventBus.getDefault().unregister(this)
    }

    private fun refreshMenuItems() {
        val currentFragment = getCurrentFragment()
        val isListOfContacts = currentFragment is ContactsFragment || currentFragment is FavoritesFragment
        binding.mainMenu.requireToolbar().menu.apply {
            findItem(R.id.clear_call_history).isVisible = currentFragment == getRecentsFragment()
            findItem(R.id.sort).isVisible = isListOfContacts
            findItem(R.id.filter).isVisible = isListOfContacts
            findItem(R.id.create_new_contact).isVisible = currentFragment == getContactsFragment()
            findItem(R.id.change_view_type).isVisible = currentFragment == getFavoritesFragment()
            findItem(R.id.column_count).isVisible = currentFragment == getFavoritesFragment() && config.viewType == VIEW_TYPE_GRID
        }
        // The SMS page has its own new-message button; the dialpad button belongs to the call pages.
        binding.mainDialpadButton.isVisible = currentFragment !is SmsFragment
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.apply {
            requireToolbar().inflateMenu(R.menu.menu)
            toggleHideOnScroll(false)
            setupMenu()

            onSearchClosedListener = {
                getAllFragments().forEach {
                    it?.onSearchQueryChanged("")
                }
            }

            onSearchTextChangedListener = { text ->
                getCurrentFragment()?.onSearchQueryChanged(text)
            }

            // #1415 ONE Configs: the top bar's Configs icon (DialerConfigsActivity). The search bar carries no overflow
            // (no ⋮): every item of R.menu.menu is an icon action, Settings / About live in Configs.
            requireToolbar().overflowIcon = null
            requireToolbar().setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.clear_call_history -> clearCallHistory()
                    R.id.create_new_contact -> launchCreateNewContactIntent()
                    R.id.sort -> showSortingDialog(showCustomSorting = getCurrentFragment() is FavoritesFragment)
                    R.id.filter -> showFilterDialog()
                    R.id.change_view_type -> changeViewType()
                    R.id.column_count -> changeColumnCount()
                    else -> return@setOnMenuItemClickListener false
                }
                return@setOnMenuItemClickListener true
            }
        }
    }

    private fun changeColumnCount() {
        val items = ArrayList<RadioItem>()
        for (i in 1..CONTACTS_GRID_MAX_COLUMNS_COUNT) {
            items.add(RadioItem(i, resources.getQuantityString(R.plurals.column_counts, i, i)))
        }

        val currentColumnCount = config.contactsGridColumnCount
        RadioGroupDialog(this, ArrayList(items), currentColumnCount) {
            val newColumnCount = it as Int
            if (currentColumnCount != newColumnCount) {
                config.contactsGridColumnCount = newColumnCount
                getFavoritesFragment()?.columnCountChanged()
            }
        }
    }

    private fun changeViewType() {
        ChangeViewTypeDialog(this) {
            refreshMenuItems()
            getFavoritesFragment()?.refreshItems()
        }
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun checkContactPermissions() {
        handlePermission(PERMISSION_READ_CONTACTS) {
            initFragments()
        }
    }

    private fun clearCallHistory() {
        val confirmationText = "${getString(R.string.clear_history_confirmation)}\n\n${getString(R.string.cannot_be_undone)}"
        ConfirmationDialog(this, confirmationText) {
            RecentsHelper(this).removeAllRecentCalls(this) {
                runOnUiThread {
                    getRecentsFragment()?.refreshItems(invalidate = true)
                }
            }
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcuts() {
        val appIconColor = config.appIconColor
        if (isNougatMR1Plus() && config.lastHandledShortcutColor != appIconColor) {
            val launchDialpad = getLaunchDialpadShortcut(appIconColor)

            try {
                shortcutManager.dynamicShortcuts = listOf(launchDialpad)
                config.lastHandledShortcutColor = appIconColor
            } catch (ignored: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getLaunchDialpadShortcut(appIconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.dialpad)
        val drawable = resources.getDrawable(R.drawable.shortcut_dialpad)
        (drawable as LayerDrawable).findDrawableByLayerId(R.id.shortcut_dialpad_background).applyColorFilter(appIconColor)
        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, DialpadActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        return ShortcutInfo.Builder(this, "launch_dialpad")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .build()
    }

    private fun visibleTabs() = visibleDialerTabs(config.showTabs)

    private fun initFragments() {
        binding.viewPager.offscreenPageLimit = 2
        binding.viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrollStateChanged(state: Int) {}

            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

            override fun onPageSelected(position: Int) {
                onTabSelected(position)
            }
        })

        // selecting the proper tab sometimes glitches, add an extra selector to make sure we have it right
        binding.viewPager.post {
            Handler().postDelayed({
                var wantedTab = getDefaultTab()

                // open the Recents tab if we got here by clicking a missed call notification
                if (intent.action == Intent.ACTION_VIEW && config.showTabs and TAB_CALL_HISTORY > 0) {
                    wantedTab = visibleTabs().indexOfFirst { it.visibilityMask == TAB_CALL_HISTORY }.coerceAtLeast(wantedTab)
                }

                binding.viewPager.currentItem = wantedTab
                onTabSelected(wantedTab)
            }, 100L)
        }

        binding.mainDialpadButton.setOnClickListener {
            launchDialpad()
        }

        binding.viewPager.onGlobalLayout {
            refreshMenuItems()
        }

        if (config.openDialPadAtLaunch && !launchedDialer) {
            launchDialpad()
            launchedDialer = true
        }
    }

    /** The pager landed on [position]: move the island's pill there and do what opening that page means. */
    private fun onTabSelected(position: Int) {
        val tab = visibleTabs().getOrNull(position) ?: return
        selectedSection.value = tab.sectionId
        getAllFragments().forEach {
            it?.finishActMode()
        }
        getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())

        // Opening the call history is the owner acknowledging the misses
        // it lists, which is what dismisses the system's notification.
        if (tab.visibilityMask == TAB_CALL_HISTORY) {
            clearMissedCalls()
        }
        refreshMenuItems()
    }

    @Composable
    private fun DialerShell() {
        val configs = configsPage.value
        val sectionId = if (configs != null) CONFIGS else selectedSection.value
        val shown = DialerNav.shown(shownSections.value)
        val dark = ColorUtils.calculateLuminance(getProperBackgroundColor()) < 0.5
        NavBarTopFirstRowScaffold(
            title = if (configs != null) "Configs" else DialerNav.decl.section(sectionId)?.label ?: getString(R.string.app_launcher_name),
            // The title island lists the sections on screen (each a single page), so a pick shows that page.
            // #1415 the title follows the active tab: the scaffold reads the FIRST depth-0 entry as the section, so only
            // the selected one goes here and the island's sections are its peers (the dropdown still lists them all).
            hierarchy = if (configs != null) {
                listOf(HierarchyEntry(CONFIGS, "Configs", 0, CONFIGS, selected = true))
            } else {
                listOfNotNull(DialerNav.decl.section(sectionId)?.let { HierarchyEntry(it.id, it.label, 0, it.id, selected = true) })
            },
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = DialerNav.decl.sections,
            onNavigate = { e -> selectSection(e.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { openConfigs() },
            // #1415 the dropdown's Configs ▸ General / About open the same one Configs, on that tab (no scaffold dialog).
            // #2484 that Configs is Settings > Apps Configs, inside this screen.
            onConfigsPage = { p -> openConfigs(p.id) },
            onAi = rememberSuperAppAiLauncher(),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            dark = dark,
        ) {
            TopBarDrawer { close ->
                shown.forEach { sec ->
                    Text(
                        sec.label,
                        Modifier.fillMaxWidth().clickable { selectSection(sec.id); close() }.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
            NavBarBottomHost(
                entries = shown.map { navEntry(it.id, it.label, it.icon) },
                selectedId = sectionId,
                onSelect = { selectSection(it.id) },
                dark = dark,
            ) {
                val collapse = LocalNavChromeCollapse.current
                SideEffect { collapseTarget = collapse }
                Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = {
                        // The shell's chrome owns the window insets (status bar above, nav bar below), so the Fossify pages get none.
                        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, _ -> WindowInsetsCompat.CONSUMED }
                        ChromeScrollHooks.install(binding.root) { delta -> collapseTarget?.onScrollDelta(delta) }
                        binding.root
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                // #1415 the SIMs tab: drawn over the pager (which stays composed), each SIM's info and its usage.
                // #1415 Keypad likewise: an in-shell keypad (the bars stay); a call goes through the provider chooser.
                if (sectionId in DialerNav.NON_PAGER) {
                    val c = com.diegonmarcos.superapp.themebg.ThemeBackground.colors(dark)
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.top, c.bottom)))) {
                        when (sectionId) {
                            DialerNav.SIMS -> SimsOverviewPage(c)
                            DialerNav.VOIP -> org.fossify.phone.nav.VoipPage(c)
                            else -> org.fossify.phone.nav.KeypadPage(c, onCall = { n -> startCallWithProviderChooser(n, n) }, onFullDialpad = { n -> launchDialpad(n) })
                        }
                    }
                }
                // #2484 Settings > Apps Configs, over the pager (which stays composed).
                if (configs != null) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                            DialerConfigsScreen(
                                dark, configs, configsHighlight, onBack = { configsPage.value = null },
                                onAppSettings = { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) },
                            )
                        }
                    }
                }
                }
            }
        }
    }

    /** #1415 THE one way into Configs, optionally on one of its top-nav tabs. */
    private fun openConfigs(page: String? = null) {
        configsPage.value = page.orEmpty()
    }

    /** #2032 #2484 a launch intent that names a Configs page (another fleet app, or DialerConfigsActivity's redirect). */
    private fun openLinkedConfigs(intent: Intent?) {
        val page = intent?.getStringExtra(DialerConfigsActivity.EXTRA_PAGE) ?: return
        configsHighlight = intent.getStringArrayExtra(DialerConfigsActivity.EXTRA_HIGHLIGHT)?.toSet().orEmpty()
        openConfigs(page)
    }

    /** A tap on the bottom nav: show that section's page. */
    /** #2499 also what a tile of Home's generated grid taps. */
    internal fun selectSection(sectionId: String) {
        if (sectionId == CONFIGS) {
            openConfigs()
            return
        }
        configsPage.value = null
        when (sectionId) {
            DialerNav.KEYPAD, DialerNav.VOIP, DialerNav.SIMS -> { selectedSection.value = sectionId; return }
        }
        if (selectedSection.value in DialerNav.NON_PAGER) {
            selectedSection.value = sectionId
        }
        val index = visibleTabs().indexOfFirst { it.sectionId == sectionId }
        if (index >= 0) {
            binding.viewPager.currentItem = index
        }
    }

    private fun setupTabs() {
        binding.viewPager.adapter = null
        val tabs = visibleTabs()
        shownSections.value = DialerNav.shown(tabs.map { it.sectionId }).map { it.id }
        selectedSection.value = tabs.getOrNull(binding.viewPager.currentItem)?.sectionId ?: tabs.firstOrNull()?.sectionId.orEmpty()

        storedShowTabs = config.showTabs
        storedStartNameWithSurname = config.startNameWithSurname
    }

    private fun refreshItems() {
        if (isDestroyed || isFinishing) {
            return
        }

        binding.apply {
            if (viewPager.adapter == null) {
                viewPager.adapter = ViewPagerAdapter(this@MainActivity)
                viewPager.currentItem = getDefaultTab()
                viewPager.onGlobalLayout {
                    refreshFragments()
                }
            } else {
                refreshFragments()
            }
        }
    }

    /**
     * Cloud Dialer: Home's "see all" and its missed-calls card both land on the
     * call history, which is the page that holds the rows they summarise.
     */
    /**
     * #2093 Row taps of the SuperApp's Notify > Boards > Inboxes (`extapp:cloud-dialer#page:...`, the intent extra shortcut_action):
     * `page:calls` opens the call history, `page:call/<who>` opens it narrowed to that contact. The tab is selected after the
     * pager's own start-up selection (the same 100 ms the launch uses), so the link wins.
     */
    private fun openPageLink(link: PageLink.Link?) {
        link ?: return
        if (link.kind != DialerUnreadReport.CALLS_PAGE && link.kind != DialerUnreadReport.CALL_PAGE) return
        binding.viewPager.postDelayed({
            openCallHistoryTab()
            if (link.kind == DialerUnreadReport.CALL_PAGE) getRecentsFragment()?.showContact(link.seg(0))
        }, 300L)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLinkedConfigs(intent)
        openPageLink(PageLink.consume(intent))
    }

    fun openCallHistoryTab() {
        configsPage.value = null
        val callHistoryIndex = visibleTabs().indexOfFirst { it.visibilityMask == TAB_CALL_HISTORY }
        if (callHistoryIndex >= 0) {
            binding.viewPager.currentItem = callHistoryIndex
        }
    }

    private fun launchDialpad(number: String = "") {
        Intent(applicationContext, DialpadActivity::class.java).apply {
            if (number.isNotEmpty()) { action = Intent.ACTION_DIAL; data = android.net.Uri.fromParts("tel", number, null) }
            startActivity(this)
        }
    }

    fun refreshFragments() {
        cacheContacts()
        getHomeFragment()?.refreshItems()
        getContactsFragment()?.refreshItems()
        getFavoritesFragment()?.refreshItems()
        getRecentsFragment()?.refreshItems()
        getSmsFragment()?.refreshItems()
    }

    private fun getAllFragments(): List<MyViewPagerFragment<*>?> = visibleTabs().map { tab ->
        when {
            tab.visibilityMask == TAB_CONTACTS -> getContactsFragment()
            tab.visibilityMask == TAB_FAVORITES -> getFavoritesFragment()
            tab.visibilityMask == TAB_CALL_HISTORY -> getRecentsFragment()
            tab.layoutResourceId == R.layout.fragment_sms -> getSmsFragment()
            else -> getHomeFragment()
        }
    }

    private fun getCurrentFragment(): MyViewPagerFragment<*>? = getAllFragments().getOrNull(binding.viewPager.currentItem)

    private fun getHomeFragment(): HomeFragment? = findViewById(R.id.home_fragment)

    private fun getContactsFragment(): ContactsFragment? = findViewById(R.id.contacts_fragment)

    private fun getFavoritesFragment(): FavoritesFragment? = findViewById(R.id.favorites_fragment)

    private fun getRecentsFragment(): RecentsFragment? = findViewById(R.id.recents_fragment)

    private fun getSmsFragment(): SmsFragment? = findViewById(R.id.sms_fragment)

    /**
     * Which page the app lands on. Home unless the owner explicitly chose one
     * of the other three in Settings, because a page whose whole job is to
     * summarise his calling life is worth nothing behind a swipe.
     *
     * commons' TAB_LAST_USED is the shipping default of that setting and has no
     * spare bit of its own, so this fork reads it as "Home" and Settings labels
     * it that way — see SettingsActivity.setupDefaultTab.
     */
    private fun getDefaultTab(): Int = visibleTabs()
        .indexOfFirst { it.visibilityMask == config.defaultTab }
        .coerceAtLeast(HOME_TAB_INDEX)

    private fun showSortingDialog(showCustomSorting: Boolean) {
        ChangeSortingDialog(this, showCustomSorting) {
            getFavoritesFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    private fun showFilterDialog() {
        FilterContactSourcesDialog(this) {
            getFavoritesFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getRecentsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    fun cacheContacts() {
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        ContactsHelper(this).getContacts(getAll = true, showOnlyContactsWithNumbers = true) { contacts ->
            if (SMT_PRIVATE !in config.ignoredContactSources) {
                val privateContacts = MyContactsContentProvider.getContacts(this, privateCursor)
                if (privateContacts.isNotEmpty()) {
                    contacts.addAll(privateContacts)
                    contacts.sort()
                }
            }

            try {
                cachedContacts.clear()
                cachedContacts.addAll(contacts)
            } catch (ignored: Exception) {
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshCallLog(event: Events.RefreshCallLog) {
        getRecentsFragment()?.refreshItems()
    }
}


