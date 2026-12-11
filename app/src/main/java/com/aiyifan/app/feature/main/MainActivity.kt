package com.aiyifan.app.feature.main

import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.feature.startup.StartupActivity

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.databinding.ActivityMainBinding
import com.aiyifan.app.databinding.ItemBottomDestinationBinding
import com.aiyifan.app.feature.anime.AnimeExploreFragment
import com.aiyifan.app.feature.download.DownloadLibraryFragment
import com.aiyifan.app.feature.home.HomeFragment
import com.aiyifan.app.feature.shortdrama.ShortDramaFragment
import com.aiyifan.app.feature.mine.MineFragment

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var downloadRecovery: Job? = null
    private val navRailViews = mutableMapOf<Destination, TextView>()
    private var selectedDestination = Destination.HOME

    override fun onStart() {
        super.onStart()
        if (!::binding.isInitialized) return
        downloadRecovery = lifecycleScope.launch {
            try { AppGraph.downloadRepository.recoverFromForeground() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                android.widget.Toast.makeText(this@MainActivity, R.string.download_operation_failed, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onStop() {
        downloadRecovery?.cancel()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        setupEdgeToEdge(navigationBackdropColor = getColor(R.color.surface)
            .takeIf { resources.configuration.screenWidthDp < 600 }) {
            ::binding.isInitialized && currentDestination == Destination.MINE &&
                (supportFragmentManager.findFragmentByTag(MineFragment::class.java.name) as? MineFragment)
                    ?.headerCoversStatusBar() != false
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Mine's header handles its own top inset.
        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val compact = isCompactLayout()
            view.updatePadding(
                left = if (compact) bars.left else 0,
                top = if (compact && currentDestination == Destination.MINE) 0 else bars.top,
                right = if (compact) bars.right else 0,
                bottom = if (!compact && currentDestination == Destination.DOWNLOADS) bars.bottom else 0,
            )
            insets
        }

        val initialDestination = restoreDestination(savedInstanceState)
        if (isCompactLayout()) setupBottomTabs(initialDestination) else setupNavigationRail(initialDestination)
        applyContentMaxWidth()
        show(fragmentFor(initialDestination))
        ViewCompat.requestApplyInsets(window.decorView)
    }

    /**
     * 与 layout-w600dp 使用同一判据：可用宽度 >= 600dp 走侧边导航。
     * 不用 binding 是否为空来推断，避免布局目录调整后与判断逻辑脱节；
     * 同时以 navigationRail 是否存在兜底，防止两者短暂不一致时取到空引用。
     */
    private fun isCompactLayout(): Boolean =
        resources.configuration.screenWidthDp < 600 || binding.navigationRail == null

    private fun setupBottomTabs(initialDestination: Destination) {
        binding.bottomTabs.applySystemBarsPadding(left = true, right = true, bottom = true, growHeight = true)
        for (destination in destinations) {
            val tab = binding.bottomTabs.newTab().setText(destination.label)
            tab.customView = ItemBottomDestinationBinding.inflate(layoutInflater).apply {
                destinationLabel.text = tab.text
                destinationIcon.setImageResource(iconFor(destination))
            }.root
            binding.bottomTabs.addTab(tab, false)
        }
        binding.bottomTabs.getTabAt(destinations.indexOf(initialDestination))?.select()
        renderBottomSelection(destinations.indexOf(initialDestination))
        binding.bottomTabs.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) {
                renderBottomSelection(tab.position)
                show(fragmentFor(destinations[tab.position]))
                ViewCompat.requestApplyInsets(window.decorView)
            }

            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) = Unit

            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) = Unit
        })
    }

    private fun setupNavigationRail(initialDestination: Destination) {
        val rail = requireNotNull(binding.navigationRail) { "navigationRail 仅存在于宽屏布局" }
        rail.removeAllViews()
        navRailViews.clear()
        for (destination in destinations) {
            val item = LayoutInflater.from(this).inflate(R.layout.item_navigation_rail, rail, false) as TextView
            val size = resources.getDimensionPixelSize(R.dimen.dp_24)
            val icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(this, iconFor(destination))?.mutate()
            icon?.setBounds(0, 0, size, size)
            item.setCompoundDrawablesRelative(null, icon, null, null)
            item.setText(destination.label)
            item.setOnClickListener { selectDestination(destination) }
            rail.addView(item)
            navRailViews[destination] = item
        }
        binding.navigationRailScroll?.applySystemBarsPadding(top = true, bottom = true)
        renderRailSelection(initialDestination)
    }

    private fun renderRailSelection(selected: Destination) {
        selectedDestination = selected
        navRailViews.forEach { (destination, item) ->
            val active = destination == selected
            val color = getColor(if (active) R.color.accent else R.color.text_secondary)
            item.compoundDrawablesRelative[1]?.setTint(color)
            item.setTextColor(color)
            item.isSelected = active
        }
    }

    private fun iconFor(destination: Destination): Int = when (destination) {
        Destination.HOME -> R.drawable.ic_home
        Destination.SHORT_DRAMA -> R.drawable.ic_movie
        Destination.ANIME -> R.drawable.ic_live_tv
        Destination.DOWNLOADS -> R.drawable.ic_download
        Destination.MINE -> R.drawable.ic_person
    }

    /**
     * 大屏下把内容区限制在 content_max_width 并居中；窄屏（如手机横屏）则铺满。
     * 用代码而非 XML 固定宽度，过窄的屏幕上才不会溢出到导航栏下方。
     */
    private fun applyContentMaxWidth() {
        if (isCompactLayout()) return
        val container = binding.fragmentContainer
        container.post { resizeContent(container) }
        // 清单未声明 configChanges，旋转与分屏会重建 Activity；
        // 但相邻大屏窗口调整只触发布局，这里监听容器宽度兜住
        (container.parent as? android.view.View)?.addOnLayoutChangeListener { _, _, _, right, _, _, _, oldRight, _ ->
            if (right != oldRight) resizeContent(container)
        }
    }

    private fun resizeContent(container: android.view.View) {
        val parent = container.parent as? android.view.View ?: return
        val available = parent.width
        if (available <= 0) return
        val maxWidth = resources.getDimensionPixelSize(R.dimen.content_max_width)
        val target = maxWidth.coerceAtMost(available)
        (container.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let { params ->
            if (params.width != target) {
                params.width = target
                container.layoutParams = params
            }
        }
    }

    private fun renderBottomSelection(selectedPosition: Int) {
        for (index in 0 until binding.bottomTabs.tabCount) {
            val item = binding.bottomTabs.getTabAt(index)?.customView ?: continue
            val active = index == selectedPosition
            val color = getColor(if (active) R.color.accent_text else R.color.text_secondary)
            ItemBottomDestinationBinding.bind(item).apply {
                root.isSelected = active
                destinationIcon.setColorFilter(color)
                destinationLabel.setTextColor(color)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) {
            outState.putString(KEY_SELECTED_DESTINATION, currentDestination.name)
        }
        super.onSaveInstanceState(outState)
    }

    private fun restoreDestination(state: Bundle?): Destination {
        val savedName = state?.getString(KEY_SELECTED_DESTINATION)
        val saved = if (savedName != null) {
            destinations.find { it.name == savedName }
        } else {
            legacyDestinations.getOrNull(state?.getInt(KEY_SELECTED_TAB) ?: 0)
        }
        return saved ?: Destination.HOME
    }

    private fun fragmentFor(destination: Destination): Fragment {
        supportFragmentManager.findFragmentByTag(destination.fragmentType.name)?.let { return it }
        return when (destination) {
            Destination.HOME -> HomeFragment.newInstance(intent.getStringExtra(EXTRA_CATEGORY_ID))
            Destination.SHORT_DRAMA -> ShortDramaFragment()
            Destination.ANIME -> AnimeExploreFragment()
            Destination.DOWNLOADS -> DownloadLibraryFragment()
            Destination.MINE -> MineFragment()
        }
    }

    private fun show(fragment: Fragment) {
        val transaction = supportFragmentManager.beginTransaction()
        supportFragmentManager.fragments.filter { it.id == R.id.fragmentContainer && it !== fragment }.forEach {
            if (!BuildConfig.ANIME_ENABLED && it is AnimeExploreFragment) transaction.remove(it)
            else transaction.hide(it).setMaxLifecycle(it, Lifecycle.State.STARTED)
        }
        if (fragment.isAdded) transaction.show(fragment)
        else transaction.add(R.id.fragmentContainer, fragment, fragment.javaClass.name)
        transaction.setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
            .setPrimaryNavigationFragment(fragment)
            .commitNow()
    }

    fun selectHome() {
        selectDestination(Destination.HOME)
    }

    /**
     * 选中指定目的地。底部导航与侧边导航走同一条路径，
     * 调用方因此不必关心当前是哪种布局形态。
     */
    internal fun selectDestination(destination: Destination) {
        if (isCompactLayout()) {
            destinations.indexOf(destination)
                .takeIf { it >= 0 }
                ?.let { binding.bottomTabs.getTabAt(it)?.select() }
        } else {
            renderRailSelection(destination)
            show(fragmentFor(destination))
            ViewCompat.requestApplyInsets(window.decorView)
        }
    }

    /** 当前选中的目的地；底部导航与侧边导航共用这一状态。 */
    private val currentDestination: Destination
        get() = if (isCompactLayout()) {
            destinations.getOrNull(binding.bottomTabs.selectedTabPosition) ?: Destination.HOME
        } else {
            selectedDestination
        }

    /** 供测试断言当前目的地，不依赖底部导航的索引。 */
    internal val activeDestination: Destination get() = currentDestination

    internal enum class Destination(val label: Int, val fragmentType: Class<out Fragment>) {
        HOME(R.string.tab_home, HomeFragment::class.java),
        SHORT_DRAMA(R.string.tab_short_drama, ShortDramaFragment::class.java),
        ANIME(R.string.anime_entry, AnimeExploreFragment::class.java),
        DOWNLOADS(R.string.download_action, DownloadLibraryFragment::class.java),
        MINE(R.string.tab_mine, MineFragment::class.java),
    }

    companion object {
        private val legacyDestinations = Destination.entries.filter { it != Destination.ANIME }
        private val destinations = if (BuildConfig.ANIME_ENABLED) Destination.entries else legacyDestinations
        const val KEY_SELECTED_TAB = "selected_tab"
        internal const val KEY_SELECTED_DESTINATION = "selected_destination"
        const val EXTRA_CATEGORY_ID = "categoryId"

        fun intent(context: android.content.Context, categoryId: String): android.content.Intent =
            android.content.Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_CATEGORY_ID, categoryId)
    }
}
