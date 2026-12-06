package com.aiyifan.app.feature.home

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.view.children
import androidx.core.view.setMargins
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.isVisible
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.model.Category
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.ui.ChipAppearanceResolver
import com.aiyifan.app.core.ui.resumedImageRequests
import com.aiyifan.app.databinding.FragmentHomeBinding
import com.aiyifan.app.feature.history.HistoryActivity
import com.aiyifan.app.feature.search.SearchActivity
import com.aiyifan.app.feature.video.VideoPlayerActivity
import com.bumptech.glide.RequestManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val repository = AppGraph.catalogRepository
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
    private var homeRequestVersion = 0L
    private var isInitialPageLoading = false
    private var homeJob: Job? = null
    private var pageJob: Job? = null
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
        images = resumedImageRequests()
        bannerAdapter = HomeBannerAdapter(images) { video ->
            startActivity(VideoPlayerActivity.intent(requireContext(), video.mediaKey))
        }
        adapter = HomeVideoAdapter(images) { video ->
            startActivity(VideoPlayerActivity.intent(requireContext(), video.mediaKey))
        }
        continueStore = ContinueWatchingStore(requireContext().getSharedPreferences("continue_watching", android.content.Context.MODE_PRIVATE))
        continueAdapter = ContinueWatchingAdapter(
            images = images,
            onOpen = { startActivity(VideoPlayerActivity.intent(requireContext(), it.mediaKey)) },
            onHide = { continueStore.hide(it); refreshContinueWatching() },
            onAll = { startActivity(Intent(requireContext(), HistoryActivity::class.java)) },
        )
        statusAdapter = HomeStatusAdapter { loadHome(forceRefresh = true) }
        val grid = GridLayoutManager(requireContext(), 2)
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
        binding.videoRecycler.layoutManager = grid
        binding.videoRecycler.adapter = ConcatAdapter(bannerAdapter, continueAdapter, statusAdapter, adapter)
        refreshContinueWatching()
        binding.homeRefresh.setColorSchemeResources(R.color.accent)
        binding.homeRefresh.setProgressBackgroundColorSchemeResource(R.color.surface)
        binding.videoRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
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
        binding.searchBox.setOnClickListener { startActivity(Intent(requireContext(), SearchActivity::class.java)) }
        binding.historyButton.setOnClickListener { startActivity(Intent(requireContext(), HistoryActivity::class.java)) }
        binding.navigationButton.setOnClickListener {
            startActivity(Intent(requireContext(), com.aiyifan.app.feature.navigation.NavigationActivity::class.java))
        }
        binding.homeRefresh.setOnRefreshListener { loadHome(forceRefresh = true) }
        // 顶部栏可随列表滚出屏幕：只有列表真正到顶时才允许下拉刷新，
        // 否则下拽手势会先被 SwipeRefreshLayout 吃掉，AppBarLayout 收不回去
        binding.homeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.videoRecycler.canScrollVertically(-1)
        }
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

    private fun isNetworkAvailable(): Boolean {
        val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun updateConnectivity() {
        val available = isNetworkAvailable()
        val connectivityChanged = networkAvailable != available
        val wasOffline = networkAvailable == false || statusAdapter.status == HomeStatus.OFFLINE
        val needsInitialLoad = statusAdapter.status == HomeStatus.LOADING && !isInitialPageLoading
        networkAvailable = available
        if (!available) {
            if (connectivityChanged || statusAdapter.status != HomeStatus.OFFLINE) showOffline()
        } else if (connectivityChanged || wasOffline || needsInitialLoad) {
            loadHome(forceRefresh = wasOffline)
        }
    }

    private fun cancelRequests() {
        homeRequestVersion++
        homeJob?.cancel()
        pageJob?.cancel()
        homeJob = null
        pageJob = null
        isInitialPageLoading = false
        pagination.cancelPending()
        adapter.setLoadMoreLoading(false)
        _binding?.homeRefresh?.isRefreshing = false
    }

    private fun showOffline() {
        networkAvailable = false
        cancelRequests()
        showStatus(HomeStatus.OFFLINE)
        refreshContinueWatching()
    }

    private fun showStatus(status: HomeStatus) {
        pagination.clear()
        bannerAdapter.submitList(emptyList())
        adapter.submitList(emptyList())
        renderFeedStatus(status)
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
        val requestVersion = ++homeRequestVersion
        isInitialPageLoading = true
        pagination.cancelPending()
        adapter.setLoadMoreLoading(false)
        val hasContent = pagination.hasContent
        if (!hasContent) {
            binding.homeRefresh.isRefreshing = false
            renderFeedStatus(HomeStatus.LOADING)
        }
        homeJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val categories = repository.getCategories()
                if (!isCurrentRequest(requestVersion)) return@launch
                val category = categories.firstOrNull { it.id == selectedCategory?.id }
                    ?: categories.firstOrNull { it.id == initialCategoryId }
                    ?: categories.firstOrNull()
                selectedCategory = category
                renderCategories(categories)
                if (category == null) {
                    showStatus(HomeStatus.EMPTY)
                    return@launch
                }
                submitHomeFeed(category, requestVersion, forceRefresh)
            } catch (exception: Throwable) {
                if (exception is CancellationException) throw exception
                if (isCurrentRequest(requestVersion)) {
                    when {
                        !isNetworkAvailable() -> showOffline()
                        hasContent -> showToast(getString(R.string.home_refresh_failed))
                        else -> showStatus(HomeStatus.ERROR)
                    }
                }
            } finally {
                if (isCurrentRequest(requestVersion)) {
                    isInitialPageLoading = false
                    _binding?.homeRefresh?.isRefreshing = false
                }
            }
        }
    }

    private fun refreshContinueWatching() {
        continueJob?.cancel()
        continueJob = viewLifecycleOwner.lifecycleScope.launch {
            val records = repository.getHistory()
            val visible = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                continueStore.visible(records)
            }
            if (isResumed) continueAdapter.submitRecords(visible)
        }
    }

    private fun submitFeed(videos: List<VideoSummary>) {
        val sections = HomeFeedSections.from(videos)
        bannerAdapter.submitList(sections.banner)
        adapter.submitList(sections.cards)
        renderFeedStatus(if (videos.isEmpty()) HomeStatus.EMPTY else HomeStatus.CONTENT)
    }

    private fun renderFeedStatus(status: HomeStatus) {
        val showSkeleton = status == HomeStatus.LOADING
        binding.homeRefresh.isEnabled = !showSkeleton
        bannerAdapter.showSkeleton(showSkeleton)
        statusAdapter.submitStatus(status)
        binding.homeCategorySkeleton.root.isVisible =
            showSkeleton && binding.categoryContainer.childCount == 0
    }

    private fun renderCategories(categories: List<Category>) {
        binding.categoryContainer.removeAllViews()
        categories.forEach { category ->
            val appearance = ChipAppearanceResolver.forSelection(category.id == selectedCategory?.id)
            val tab = TextView(requireContext()).apply {
                text = category.name
                textSize = 14f
                tag = category.id
                setTextColor(resources.getColor(appearance.textColorRes, null))
                setBackgroundResource(appearance.backgroundRes)
                val params = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                params.setMargins(4)
                layoutParams = params
                setOnClickListener {
                    if (selectCategory(category)) binding.categoryScroll.smoothCenterChild(it)
                }
            }
            binding.categoryContainer.addView(tab)
        }
        binding.homeCategorySkeleton.root.isVisible = false
    }

    private fun selectCategory(category: Category): Boolean {
        if (!isNetworkAvailable()) {
            showOffline()
            return false
        }
        homeJob?.cancel()
        pageJob?.cancel()
        val requestVersion = ++homeRequestVersion
        selectedCategory = category
        isInitialPageLoading = true
        binding.categoryContainer.children.forEach { tab ->
            val appearance = ChipAppearanceResolver.forSelection(tab.tag == category.id)
            tab.setBackgroundResource(appearance.backgroundRes)
            (tab as TextView).setTextColor(resources.getColor(appearance.textColorRes, null))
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
