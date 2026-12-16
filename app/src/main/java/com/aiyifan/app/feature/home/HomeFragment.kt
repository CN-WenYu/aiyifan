package com.aiyifan.app.feature.home

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.view.children
import androidx.core.view.isNotEmpty
import androidx.core.view.setMargins
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.isVisible
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.isAnimeKey
import com.aiyifan.app.core.data.HomeVideoPage
import com.aiyifan.app.core.data.withReleaseDate
import com.aiyifan.app.core.model.Category
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.ui.ContentStatusKind
import com.aiyifan.app.core.ui.PressFeedbackTier
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.attachPressFeedback
import com.aiyifan.app.core.ui.catalogChip
import com.aiyifan.app.core.ui.hasValidatedInternet
import com.aiyifan.app.core.ui.renderContentStatus
import com.aiyifan.app.core.ui.replayStaggeredEntrance
import com.aiyifan.app.core.ui.resumedImageRequests
import com.aiyifan.app.core.ui.setCollapsingEnabled
import com.aiyifan.app.core.ui.syncStatusViewportPadding
import com.aiyifan.app.databinding.FragmentHomeBinding
import com.aiyifan.app.feature.history.HistoryActivity
import com.aiyifan.app.feature.navigation.NavigationActivity
import com.aiyifan.app.feature.navigation.NavigationResultsActivity
import com.aiyifan.app.feature.search.SearchActivity
import com.aiyifan.app.feature.video.VideoPlayerActivity
import com.bumptech.glide.RequestManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val repository = AppGraph.catalogRepository
    private val navigationRepository = AppGraph.channelNavigationRepository
    private lateinit var adapter: HomeVideoAdapter
    private lateinit var bannerAdapter: HomeBannerAdapter
    private lateinit var continueAdapter: ContinueWatchingAdapter
    private lateinit var statusAdapter: HomeStatusAdapter
    @VisibleForTesting
    internal lateinit var images: RequestManager
        private set
    private var continueJob: Job? = null
    private lateinit var continueStore: ContinueWatchingStore
    private var removeHistoryListener: (() -> Unit)? = null
    private val pagination = HomeFeedPagination()
    private var selectedCategory: Category? = null
    private var currentFeedStatus: HomeStatus = HomeStatus.LOADING
    private var homeRequestVersion = 0L
    private var isInitialPageLoading = false
    private var homeJob: Job? = null
    private var snapshotJob: Job? = null
    private var navigationJob: Job? = null
    private var navigationRefreshPending = false
    private var pageJob: Job? = null
    private lateinit var releaseDateJobs: Job
    private var connectivityCallback: ConnectivityManager.NetworkCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var networkAvailable: Boolean? = null
    private val connectivityManager: ConnectivityManager
        get() = requireContext().getSystemService(ConnectivityManager::class.java)

    private val initialCategoryId: String?
        get() = arguments?.getString(ARG_INITIAL_CATEGORY_ID)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        releaseDateJobs = Job(viewLifecycleOwner.lifecycleScope.coroutineContext[Job])
        images = resumedImageRequests()
        bannerAdapter = HomeBannerAdapter(images) { video ->
            startActivity(VideoPlayerActivity.intent(requireContext(), video.mediaKey, autoPlayAnime = video.mediaKey.isAnimeKey()))
        }
        adapter = HomeVideoAdapter(images) { video ->
            startActivity(VideoPlayerActivity.intent(requireContext(), video.mediaKey, autoPlayAnime = video.mediaKey.isAnimeKey()))
        }
        continueStore = ContinueWatchingStore(requireContext().getSharedPreferences("continue_watching", android.content.Context.MODE_PRIVATE))
        continueAdapter = ContinueWatchingAdapter(
            images = images,
            onOpen = { startActivity(VideoPlayerActivity.intent(requireContext(), it.mediaKey, autoPlayAnime = it.mediaKey.isAnimeKey())) },
            onHide = { continueStore.hide(it); refreshContinueWatching() },
            onAll = { startActivity(Intent(requireContext(), HistoryActivity::class.java)) },
        )
        statusAdapter = HomeStatusAdapter { loadHome(forceRefresh = true) }
        val grid = GridLayoutManager(requireContext(), 3)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                when {
                    position < bannerAdapter.itemCount -> grid.spanCount
                    position < bannerAdapter.itemCount + continueAdapter.itemCount -> grid.spanCount
                    position < bannerAdapter.itemCount + continueAdapter.itemCount + statusAdapter.itemCount -> grid.spanCount
                    else -> adapter.spanSizeAt(
                        position - bannerAdapter.itemCount - continueAdapter.itemCount - statusAdapter.itemCount,
                        grid.spanCount,
                    )
                }
        }
        binding.videoRecycler.applySystemBarsPadding(bottom = true)
        binding.videoRecycler.setRootDockBottomFade(true)
        binding.videoRecycler.layoutManager = grid
        binding.videoRecycler.adapter = ConcatAdapter(bannerAdapter, continueAdapter, statusAdapter, adapter)
        refreshContinueWatching()
        binding.homeRefresh.setColorSchemeResources(R.color.accent)
        binding.homeRefresh.setProgressBackgroundColorSchemeResource(R.color.surface)
        binding.videoRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                bannerAdapter.updateViewport()
                if (dy <= 0 || recyclerView.canScrollVertically(1) || isInitialPageLoading || networkAvailable != true) return
                val category = selectedCategory ?: return
                val page = pagination.beginNextPage()
                if (page == null) {
                    if (!pagination.hasMore) showToast("没有更多了")
                    return
                }
                val requestVersion = homeRequestVersion
                recyclerView.post {
                    if (isCurrentRequest(requestVersion) && selectedCategory?.id == category.id) {
                        loadNextPage(category, page, requestVersion)
                    }
                }
            }
        })
        binding.homeCatalogActions.catalogSearch.attachPressFeedback(PressFeedbackTier.ICON)
        binding.homeCatalogActions.catalogHistory.attachPressFeedback(PressFeedbackTier.ICON)
        binding.navigationButton.attachPressFeedback(PressFeedbackTier.ICON)
        binding.homeCatalogActions.catalogSearch.setOnClickListener { startActivity(Intent(requireContext(), SearchActivity::class.java)) }
        binding.homeCatalogActions.catalogHistory.setOnClickListener { startActivity(Intent(requireContext(), HistoryActivity::class.java)) }
        binding.navigationButton.setOnClickListener {
            val channels = AppGraph.channelNavigationRepository.cachedChannels()
            startActivity(if (channels.isEmpty()) NavigationActivity.fromHome(requireContext())
                else NavigationResultsActivity.forChannels(requireContext(), channels, selectedCategory?.id))
        }
        binding.homeRefresh.setOnRefreshListener { loadHome(forceRefresh = true) }
        // 顶部栏可随列表滚出屏幕：只有列表真正到顶时才允许下拉刷新，
        // 否则下拽手势会先被 SwipeRefreshLayout 吃掉，AppBarLayout 收不回去
        binding.homeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.videoRecycler.canScrollVertically(-1)
        }
        binding.homeFullStatusContainer.syncStatusViewportPadding(
            binding.homeAppBar,
            resources.getDimensionPixelSize(R.dimen.floating_dock_clearance),
        )
    }

    private fun observeConnectivity() {
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun refreshConnectivity() {
                mainHandler.post {
                    if (connectivityCallback === this && _binding != null) updateConnectivity()
                }
            }
            override fun onAvailable(network: Network) = refreshConnectivity()
            override fun onLost(network: Network) = refreshConnectivity()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshConnectivity()
        }
        connectivityCallback = callback
        connectivityManager.registerDefaultNetworkCallback(callback)
        updateConnectivity()
    }

    private fun isNetworkAvailable() = requireContext().hasValidatedInternet()

    private fun updateConnectivity() {
        val available = isNetworkAvailable()
        val connectivityChanged = networkAvailable != available
        val wasOffline = networkAvailable == false || currentFeedStatus == HomeStatus.OFFLINE
        val needsInitialLoad = currentFeedStatus == HomeStatus.LOADING && !isInitialPageLoading
        networkAvailable = available
        if (!available) {
            if (connectivityChanged || currentFeedStatus != HomeStatus.OFFLINE) showOffline()
        } else if (connectivityChanged || wasOffline || needsInitialLoad) {
            loadHome(forceRefresh = wasOffline)
        }
    }

    private fun cancelRequests() {
        homeRequestVersion++
        homeJob?.cancel()
        pageJob?.cancel()
        snapshotJob?.cancel()
        homeJob = null
        pageJob = null
        snapshotJob = null
        isInitialPageLoading = false
        pagination.cancelPending()
        adapter.setLoadMoreLoading(false)
        _binding?.homeRefresh?.isRefreshing = false
    }

    private fun showOffline() {
        networkAvailable = false
        cancelRequests()
        releaseDateJobs.cancelChildren()
        showStatus(HomeStatus.OFFLINE)
        refreshContinueWatching()
    }

    private fun showStatus(status: HomeStatus) {
        pagination.clear()
        bannerAdapter.submitList(emptyList())
        adapter.submitList(emptyList())
        renderFeedStatus(status)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.videoRecycler.replayStaggeredEntrance { adapter.isVideoCard(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        observeConnectivity()
        bannerAdapter.setBannerVisible(true)
        refreshContinueWatching()
        val owner = viewLifecycleOwner
        removeHistoryListener = repository.addHistoryListener {
            owner.lifecycleScope.launch { if (isResumed) refreshContinueWatching() }
        }
    }

    override fun onPause() {
        connectivityCallback?.let { connectivityManager.unregisterNetworkCallback(it) }
        connectivityCallback = null
        cancelRequests()
        continueJob?.cancel()
        removeHistoryListener?.invoke()
        removeHistoryListener = null
        bannerAdapter.setBannerVisible(false)
        super.onPause()
    }

    private fun loadHome(forceRefresh: Boolean = false) {
        if (!isNetworkAvailable()) {
            showOffline()
            return
        }
        networkAvailable = true
        homeJob?.cancel()
        pageJob?.cancel()
        releaseDateJobs.cancelChildren()
        snapshotJob?.cancel()
        val requestVersion = ++homeRequestVersion
        isInitialPageLoading = true
        pagination.cancelPending()
        adapter.setLoadMoreLoading(false)
        if (!pagination.hasContent) {
            binding.homeRefresh.isRefreshing = false
            // 先展示上次的首屏快照，网络结果回来后静默替换；
            // 快照只用于冷启动，下拉刷新与换分类不走这条路径。
            if (!forceRefresh) showSnapshotBeforeNetwork(requestVersion)
            if (!pagination.hasContent) renderFeedStatus(HomeStatus.LOADING)
        }
        homeJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val categories = repository.getCategories()
                if (!isCurrentRequest(requestVersion)) return@launch
                val category = categories.firstOrNull { it.id == selectedCategory?.id }
                    ?: categories.firstOrNull { it.id == initialCategoryId }
                    ?: categories.firstOrNull()
                if (category != null && category.id != selectedCategory?.id && pagination.hasContent) {
                    showStatus(HomeStatus.LOADING)
                }
                selectedCategory = category
                renderCategories(categories)
                if (category == null) {
                    navigationJob?.cancel()
                    navigationRefreshPending = false
                    binding.navigationButton.isVisible = false
                    showStatus(HomeStatus.EMPTY)
                    return@launch
                }
                prepareNavigation(forceRefresh)
                submitHomeFeed(category, requestVersion, forceRefresh)
            } catch (exception: Throwable) {
                if (exception is CancellationException) throw exception
                if (isCurrentRequest(requestVersion)) {
                    when {
                        !isNetworkAvailable() -> showOffline()
                        pagination.hasContent -> showToast(getString(R.string.home_refresh_failed))
                        else -> showStatus(HomeStatus.ERROR)
                    }
                }
            } finally {
                if (isCurrentRequest(requestVersion)) {
                    snapshotJob?.cancel()
                    isInitialPageLoading = false
                    _binding?.homeRefresh?.isRefreshing = false
                }
            }
        }
    }

    private fun prepareNavigation(refresh: Boolean) {
        val button = binding.navigationButton
        if (!refresh && button.isVisible) return
        if (navigationJob?.isActive == true) {
            if (refresh) navigationRefreshPending = true
            return
        }
        button.isVisible = false
        navigationJob = viewLifecycleOwner.lifecycleScope.launch {
            do {
                navigationRefreshPending = false
                button.isVisible = try {
                    navigationRepository.loadChannels().isNotEmpty()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("HomeFragment", "Navigation categories failed to load: ${error.javaClass.simpleName}")
                    false
                }
            } while (!button.isVisible && navigationRefreshPending)
        }
    }

    private fun refreshContinueWatching() {
        continueJob?.cancel()
        continueJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val records = repository.getHistory()
                val visible = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    continueStore.visible(records)
                }
                if (isResumed) {
                    continueAdapter.submitRecords(visible)
                    if (currentFeedStatus != HomeStatus.CONTENT && currentFeedStatus != HomeStatus.LOADING) {
                        renderFeedStatus(currentFeedStatus)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("HomeFragment", "Continue watching unavailable: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun submitFeed(videos: List<VideoSummary>) {
        val sections = HomeFeedSections.from(videos)
        bannerAdapter.submitList(sections.banner)
        adapter.submitList(sections.cards)
        renderFeedStatus(if (videos.isEmpty()) HomeStatus.EMPTY else HomeStatus.CONTENT)
    }

    private fun renderFeedStatus(status: HomeStatus) {
        currentFeedStatus = status
        val showSkeleton = status == HomeStatus.LOADING
        val isFullNotice = status == HomeStatus.OFFLINE || status == HomeStatus.ERROR || status == HomeStatus.EMPTY
        val useCenteredOverlay = isFullNotice && continueAdapter.itemCount == 0
        binding.homeRefresh.isEnabled = !showSkeleton && !useCenteredOverlay
        binding.homeRefresh.isVisible = !useCenteredOverlay
        binding.homeFullStatusContainer.isVisible = useCenteredOverlay
        binding.homeAppBar.setCollapsingEnabled(!isFullNotice)
        bannerAdapter.showSkeleton(showSkeleton)
        if (useCenteredOverlay) {
            statusAdapter.submitStatus(HomeStatus.CONTENT)
            val message = when (status) {
                HomeStatus.OFFLINE -> R.string.home_status_offline
                HomeStatus.EMPTY -> R.string.home_status_empty
                HomeStatus.ERROR -> R.string.content_load_failed
                HomeStatus.CONTENT, HomeStatus.LOADING -> null
            }
            binding.homeFullNotice.renderContentStatus(
                message,
                kind = when (status) {
                    HomeStatus.OFFLINE -> ContentStatusKind.OFFLINE
                    HomeStatus.ERROR -> ContentStatusKind.ERROR
                    HomeStatus.EMPTY -> ContentStatusKind.EMPTY
                    HomeStatus.CONTENT, HomeStatus.LOADING -> null
                },
                detectOffline = false,
                onAction = { loadHome(forceRefresh = true) }.takeIf {
                    status == HomeStatus.OFFLINE || status == HomeStatus.ERROR
                },
            )
        } else {
            statusAdapter.submitStatus(status)
        }
        updateCategoryRow(showSkeleton)
    }

    private fun updateCategoryRow(loading: Boolean) {
        val hasCategories = binding.categoryContainer.isNotEmpty()
        binding.homeCategorySkeleton.root.isVisible = loading && !hasCategories
        binding.homeCategoryRow.isVisible = loading || hasCategories
    }

    private fun renderCategories(categories: List<Category>) {
        binding.categoryContainer.removeAllViews()
        categories.forEach { category ->
            val tab = requireContext().catalogChip(category.name) {
                if (selectCategory(category)) binding.categoryScroll.smoothCenterChild(it)
            }.apply {
                tag = category.id
                isSelected = category.id == selectedCategory?.id
            }
            binding.categoryContainer.addView(tab)
        }
        updateCategoryRow(loading = false)
    }

    private fun selectCategory(category: Category): Boolean {
        if (!isNetworkAvailable()) {
            showOffline()
            return false
        }
        homeJob?.cancel()
        pageJob?.cancel()
        releaseDateJobs.cancelChildren()
        val requestVersion = ++homeRequestVersion
        selectedCategory = category
        isInitialPageLoading = true
        binding.categoryContainer.children.forEach { tab ->
            tab.isSelected = tab.tag == category.id
        }
        pagination.clear()
        binding.homeRefresh.isRefreshing = false
        bannerAdapter.submitList(emptyList())
        adapter.submitList(emptyList())
        renderFeedStatus(HomeStatus.LOADING)
        homeJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                submitHomeFeed(category, requestVersion)
            } catch (exception: Throwable) {
                if (exception is CancellationException) throw exception
                if (isCurrentRequest(requestVersion)) {
                    if (!isNetworkAvailable()) showOffline() else showStatus(HomeStatus.ERROR)
                }
            } finally {
                if (isCurrentRequest(requestVersion)) {
                    isInitialPageLoading = false
                    _binding?.homeRefresh?.isRefreshing = false
                }
            }
        }
        return true
    }

    private suspend fun submitHomeFeed(category: Category, requestVersion: Long, forceRefresh: Boolean = false) {
        val response = if (forceRefresh) repository.refreshHomeVideoPage(category)
            else repository.getHomeVideoPage(category, page = 1)
        if (isCurrentRequest(requestVersion) && selectedCategory?.id == category.id) {
            submitFeed(pagination.reset(response))
            // 空结果不写快照：一次抖动不该让下次启动展示空首页。
            if (response.videos.isNotEmpty()) {
                val categories = repository.getCategories()
                repository.rememberHomeFeedSnapshot(categories, category.id, response)
                loadReleaseDates(category, 1, response, requestVersion, categories)
            }
        }
    }

    private fun loadReleaseDates(
        category: Category,
        page: Int,
        response: HomeVideoPage,
        requestVersion: Long,
        snapshotCategories: List<Category>? = null,
    ) {
        if (category.type != 1 || !isCurrentRequest(requestVersion)) return
        viewLifecycleOwner.lifecycleScope.launch(releaseDateJobs) {
            val dates = repository.loadCardReleaseDates(category.id, page, response.videos)
            ensureActive()
            if (dates.isEmpty()) return@launch
            pagination.updateReleaseDates(dates)
            adapter.updateReleaseDates(dates)
            if (snapshotCategories != null) {
                val updated = response.copy(videos = response.videos.map { it.withReleaseDate(dates) })
                repository.rememberHomeFeedSnapshot(snapshotCategories, category.id, updated)
            }
        }
    }

    /**
     * 冷启动时先把上次的首屏摆出来，缩短「白屏/骨架 → 有内容」的等待。
     * 快照缺失、解析失败或分类不可用时静默退回原有加载流程。
     */
    private fun showSnapshotBeforeNetwork(requestVersion: Long) {
        snapshotJob = viewLifecycleOwner.lifecycleScope.launch {
            val snapshot = runCatching { repository.peekHomeFeedSnapshot() }.getOrNull() ?: return@launch
            if (pagination.hasContent || !isResumed || !isCurrentRequest(requestVersion)) return@launch
            // 用户已经手动切过分类时，不要用快照覆盖他的选择。
            if (selectedCategory != null && selectedCategory?.id != snapshot.categoryId) return@launch
            // 必须按快照自己记录的分类复原：否则会把「上次浏览的分类」内容
            // 显示在默认分类标签下，标签与内容对不上。
            val categories = snapshot.categories.filterNot { it.type == 0 }
            val category = categories.firstOrNull { it.id == snapshot.categoryId } ?: return@launch
            selectedCategory = category
            renderCategories(categories)
            submitFeed(pagination.reset(snapshot.page.copy(hasMore = false)))
        }
    }

    private fun loadNextPage(category: Category, page: Int, requestVersion: Long) {
        val categoryId = category.id
        adapter.setLoadMoreLoading(true)
        pageJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = repository.getHomeVideoPage(category, page)
                if (isCurrentRequest(requestVersion) && selectedCategory?.id == categoryId) {
                    submitFeed(pagination.append(page, response))
                    loadReleaseDates(category, page, response, requestVersion)
                }
            } catch (exception: Throwable) {
                if (exception is CancellationException) throw exception
                if (isCurrentRequest(requestVersion) && selectedCategory?.id == categoryId) {
                    if (!isNetworkAvailable()) {
                        showOffline()
                        return@launch
                    }
                    pagination.fail(page)
                    adapter.setLoadMoreLoading(false)
                    showToast("加载更多失败")
                }
            }
        }
    }

    private fun isCurrentRequest(requestVersion: Long): Boolean =
        _binding != null && connectivityCallback != null && networkAvailable == true && requestVersion == homeRequestVersion

    private fun showToast(message: String) {
        context?.let { Toast.makeText(it, message, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroyView() {
        cancelRequests()
        snapshotJob?.cancel()
        snapshotJob = null
        navigationJob?.cancel()
        navigationJob = null
        navigationRefreshPending = false
        binding.videoRecycler.adapter = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_INITIAL_CATEGORY_ID = "initialCategoryId"

        fun newInstance(categoryId: String?): HomeFragment = HomeFragment().apply {
            arguments = Bundle().apply { putString(ARG_INITIAL_CATEGORY_ID, categoryId) }
        }
    }
}
