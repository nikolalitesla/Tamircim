package com.tamircim.app.data.business

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `service_categories` tablosundaki hizmet kategorisi. */
@Serializable
data class ServiceCategory(
    val id: String,
    val slug: String,
    val name: String,
    @SerialName("sort_order") val sortOrder: Int
)
