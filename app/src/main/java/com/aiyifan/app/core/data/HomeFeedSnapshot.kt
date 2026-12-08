package com.aiyifan.app.core.data

import com.aiyifan.app.core.model.Category

/** 首页首屏快照：分类与第一页卡片。不含片源、详情等会过期的数据。 */
data class HomeFeedSnapshot(
    val categories: List<Category>,
    val page: HomeVideoPage,
)
