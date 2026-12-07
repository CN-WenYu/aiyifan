package com.aiyifan.app.feature.shortdrama

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.model.ShortDramaCategory
import com.aiyifan.app.core.ui.ChipAppearanceResolver
import com.aiyifan.app.core.ui.ContentStatusKind
import com.aiyifan.app.core.ui.renderContentStatus
import com.aiyifan.app.core.ui.resumedImageRequests
import com.aiyifan.app.databinding.FragmentShortDramaBinding
import com.aiyifan.app.feature.video.VideoPlayerActivity
import com.bumptech.glide.RequestManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ShortDramaFragment : Fragment() {
    private var binding: FragmentShortDramaBinding? = null
    private var pagination = ShortDramaPagination()
    private lateinit var adapter: ShortDramaAdapter
    @VisibleForTesting
    internal lateinit var images: RequestManager
        private set
    private var requestJob: Job? = null
    private var loadingCategories = false
    private var categoryRefreshPending = false
    private var failed = false
    private var failedPage: Int? = null
    private var refreshRequired = false
    private var selectedCategory: ShortDramaCategory? = null
    private var categories: List<ShortDramaCategory> = emptyList()
    private var requestVersion = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentShortDramaBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ui = requireNotNull(binding)
        pagination = ShortDramaPagination()
        images = resumedImageRequests()
        adapter = ShortDramaAdapter(images) { video ->
            startActivity(VideoPlayerActivity.intent(requireContext(), video.mediaKey))
        }
        val layout = GridLayoutManager(requireContext(), 2)
        ui.dramaRecycler.layoutManager = layout
        ui.dramaRecycler.adapter = adapter
        ui.dramaSkeletonGrid.showSkeletonGrid()
        ui.dramaRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !failed && layout.findLastVisibleItemPosition() >= adapter.itemCount - 6) load()
            }
        })
        ui.dramaRefresh.setOnRefreshListener { reload() }
        // 只有列表真正到顶才允许下拉刷新，否则手势会先被刷新容器吃掉，顶部栏收不回去
        ui.dramaRefresh.setOnChildScrollUpCallback { _, _ -> ui.dramaRecycler.canScrollVertically(-1) }
        renderCategories()
        loadCategories()
        load(refresh = true)
    }

    private fun loadCategories(refresh: Boolean = false) {
        val ui = binding ?: return
        if (categories.isNotEmpty()) return
        if (loadingCategories) {
            if (refresh) categoryRefreshPending = true
            return
        }
        loadingCategories = true
        renderCategoryRow(ui)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                var revalidate = refresh
                do {
                    categoryRefreshPending = false
                    try {
                        val result = AppGraph.catalogRepository.getShortDramaCategories(refresh = revalidate)
                        if (binding !== ui) return@launch
                        categories = result
                        renderCategories()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.w("ShortDramaFragment", "Category request failed: ${error.javaClass.simpleName}")
                    }
                    revalidate = true
                } while (binding === ui && categories.isEmpty() && categoryRefreshPending)
            } finally {
                if (binding === ui) {
                    loadingCategories = false
                    renderCategoryRow(ui)
                }
            }
        }
    }

    private fun renderCategories() {
        val ui = binding ?: return
        ui.dramaCategoryContainer.removeAllViews()
        val all = TextView(requireContext()).apply {
            text = getString(R.string.short_drama_all)
            tag = null
            setOnClickListener {
                ui.dramaCategoryScroll.smoothCenterChild(it)
                selectCategory(null)
            }
            layoutParams = categoryLayoutParams()
        }
        ui.dramaCategoryContainer.addView(all)
        categories.forEach { category ->
            val tab = TextView(requireContext()).apply {
                text = category.name
                tag = category.id
                setOnClickListener {
                    ui.dramaCategoryScroll.smoothCenterChild(it)
                    selectCategory(category)
                }
                layoutParams = categoryLayoutParams()
            }
            ui.dramaCategoryContainer.addView(tab)
        }
        updateCategoryAppearance()
    }

    private fun renderCategoryRow(ui: FragmentShortDramaBinding) {
        val allContentFailed = failedPage == 1 && selectedCategory == null && pagination.videos.isEmpty()
        ui.dramaCategoryContainer.isInvisible = categories.isEmpty()
        ui.dramaCategorySkeleton.root.isVisible = loadingCategories
        ui.dramaCategoryScroll.isVisible = !allContentFailed && (loadingCategories || categories.isNotEmpty())
    }

    private fun reload() {
        refreshRequired = true
        load(refresh = true)
        loadCategories(refresh = true)
    }

    private fun categoryLayoutParams() = ViewGroup.MarginLayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(4, 0, 4, 0) }

    private fun updateCategoryAppearance() {
        binding?.dramaCategoryContainer?.children?.forEach { view ->
            val appearance = ChipAppearanceResolver.forSelection(view.tag == selectedCategory?.id)
            view.setBackgroundResource(appearance.backgroundRes)
            (view as TextView).setTextColor(resources.getColor(appearance.textColorRes, null))
            view.setPadding(20, 10, 20, 10)
        }
    }

    private fun selectCategory(category: ShortDramaCategory?) {
        if (selectedCategory?.id == category?.id && pagination.videos.isNotEmpty()) return
        selectedCategory = category
        requestVersion++
        requestJob?.cancel()
        pagination = ShortDramaPagination()
        adapter.submitList(null)
        updateCategoryAppearance()
        load(refresh = true)
    }

    private fun load(refresh: Boolean = false) {
        val ui = binding ?: return
        val request = pagination.begin(refresh) ?: return
        val category = selectedCategory
        val categoryId = category?.id
        val version = requestVersion
        if (refresh) requestJob?.cancel()
        failed = false
        failedPage = null
        render()
        requestJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = if (category == null && request.page == 1 && refreshRequired) {
                    AppGraph.catalogRepository.refreshShortDramaPage()
                } else if (category != null && request.page == 1 && (refresh || refreshRequired)) {
                    AppGraph.catalogRepository.refreshShortDramaPage(category)
                } else if (category != null) {
                    AppGraph.catalogRepository.getShortDramaPage(category, request.page)
                } else {
                    AppGraph.catalogRepository.getShortDramaPage(request.page)
                }
                if (version == requestVersion && selectedCategory?.id == categoryId && pagination.complete(request, response)) {
                    if (request.page == 1) refreshRequired = false
                    adapter.submitList(pagination.videos.ifEmpty { null }) {
                        if (binding === ui && request.page == 1) ui.dramaRecycler.scrollToPosition(0)
                        ui.dramaRecycler.post {
                            if (binding === ui && version == requestVersion) loadIfViewportHasRoom()
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == requestVersion && pagination.fail(request)) {
                    failed = true
                    failedPage = request.page
                    Log.w("ShortDramaFragment", "Page ${request.page} failed: ${error.javaClass.simpleName}")
                }
            } finally {
                if (binding === ui && version == requestVersion) render()
            }
        }
    }

    private fun loadIfViewportHasRoom() {
        val ui = binding ?: return
        if (!failed && !pagination.loading && pagination.hasMore && !ui.dramaRecycler.canScrollVertically(1)) load()
    }

    private fun render() {
        val ui = binding ?: return
        val empty = pagination.videos.isEmpty()
        val showSkeleton = pagination.loading && empty
        val refreshing = pagination.loading && !empty && ui.dramaRefresh.isRefreshing
        ui.dramaSkeleton.isVisible = showSkeleton
        ui.dramaRecycler.isInvisible = showSkeleton
        ui.dramaRefresh.isEnabled = !showSkeleton
        ui.dramaRefresh.isRefreshing = refreshing
        renderCategoryRow(ui)
        val bodyMessage = when {
            showSkeleton || !empty -> null
            failed -> R.string.content_load_failed
            else -> R.string.short_drama_empty
        }
        ui.dramaNotice.renderContentStatus(
            bodyMessage,
            actionLabel = if (failed) R.string.home_status_retry else R.string.content_refresh_action,
            kind = if (failed) ContentStatusKind.ERROR else ContentStatusKind.EMPTY,
            onAction = if (bodyMessage == null) null else {
                {
                    if (failed) {
                        load()
                        loadCategories(refresh = true)
                    } else {
                        reload()
                    }
                }
            },
        )
        val footerError = if (!empty && failed) {
            if (failedPage == 1) R.string.content_refresh_failed else R.string.content_append_failed
        } else null
        ui.dramaFooterError.renderContentStatus(
            footerError,
            kind = ContentStatusKind.ERROR,
            compact = true,
            onAction = if (footerError != null) ({ load() }) else null,
        )
        ui.dramaStatus.isVisible = !empty && !failed && !refreshing && (pagination.loading || !pagination.hasMore)
        ui.dramaFooter.isVisible = footerError != null || ui.dramaStatus.isVisible
        ui.dramaStatus.setText(when {
            pagination.loading -> R.string.short_drama_loading
            else -> R.string.short_drama_end
        })
    }

    override fun onDestroyView() {
        requestJob?.cancel()
        loadingCategories = false
        categoryRefreshPending = false
        binding?.dramaRecycler?.adapter = null
        binding = null
        super.onDestroyView()
    }
}
