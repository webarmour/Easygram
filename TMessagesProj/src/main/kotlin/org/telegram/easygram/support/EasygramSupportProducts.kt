/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.support

import android.net.Uri

/**
 * Product catalog and pure purchase-matching helpers for voluntary Google Play Billing support.
 *
 * Product IDs must match the products configured in Google Play Console:
 * - One-time consumable products (INAPP): [PRODUCT_SUPPORT_SMALL], [PRODUCT_SUPPORT_MEDIUM], [PRODUCT_SUPPORT_LARGE]
 * - Monthly subscription (SUBS): [PRODUCT_SUPPORT_MONTHLY]
 */
object EasygramSupportProducts {

    const val PRODUCT_SUPPORT_SMALL = "easygram_support_small"
    const val PRODUCT_SUPPORT_MEDIUM = "easygram_support_medium"
    const val PRODUCT_SUPPORT_LARGE = "easygram_support_large"
    const val PRODUCT_SUPPORT_MONTHLY = "easygram_support_monthly"

    val ONE_TIME_PRODUCT_IDS: List<String> = listOf(
        PRODUCT_SUPPORT_SMALL,
        PRODUCT_SUPPORT_MEDIUM,
        PRODUCT_SUPPORT_LARGE
    )

    val SUBSCRIPTION_PRODUCT_IDS: List<String> = listOf(
        PRODUCT_SUPPORT_MONTHLY
    )

    val ALL_PRODUCT_IDS: Set<String> = (ONE_TIME_PRODUCT_IDS + SUBSCRIPTION_PRODUCT_IDS).toSet()

    private val CATALOG_ORDER: Map<String, Int> = mapOf(
        PRODUCT_SUPPORT_SMALL to 0,
        PRODUCT_SUPPORT_MEDIUM to 1,
        PRODUCT_SUPPORT_LARGE to 2,
        PRODUCT_SUPPORT_MONTHLY to 3
    )

    enum class SupportTierKind {
        ONE_TIME,
        SUBSCRIPTION
    }

    data class OfferCandidate(
        val offerToken: String,
        val offerId: String?,
        val formattedPrice: String,
        val billingPeriod: String?
    )

    data class SupportOption(
        val productId: String,
        val kind: SupportTierKind,
        val formattedPrice: String,
        val offerToken: String? = null,
        val isActiveSubscription: Boolean = false
    )

    fun isSupportPurchase(productIds: Collection<String>?): Boolean {
        if (productIds.isNullOrEmpty()) return false
        return productIds.any { it in ALL_PRODUCT_IDS }
    }

    fun isOneTimeSupport(productIds: Collection<String>?): Boolean {
        if (productIds.isNullOrEmpty()) return false
        return productIds.any { it in ONE_TIME_PRODUCT_IDS }
    }

    fun isSubscriptionSupport(productIds: Collection<String>?): Boolean {
        if (productIds.isNullOrEmpty()) return false
        return productIds.any { it in SUBSCRIPTION_PRODUCT_IDS }
    }

    /**
     * Picks the best subscription offer for the monthly support product:
     * prefers the standard base plan ([OfferCandidate.offerId] == null) with a valid token and price,
     * falling back to the first valid offer if only promotional/tagged offers exist.
     */
    fun selectBestSubscriptionOffer(offers: List<OfferCandidate>): OfferCandidate? {
        val valid = offers.filter { it.offerToken.isNotBlank() && it.formattedPrice.isNotBlank() }
        if (valid.isEmpty()) return null
        return valid.firstOrNull { it.offerId.isNullOrEmpty() } ?: valid.first()
    }

    fun sortOptions(options: List<SupportOption>): List<SupportOption> {
        return options.sortedBy { CATALOG_ORDER[it.productId] ?: Int.MAX_VALUE }
    }

    fun pickDefaultSelection(options: List<SupportOption>): String? {
        if (options.isEmpty()) return null
        if (options.any { it.productId == PRODUCT_SUPPORT_MEDIUM }) {
            return PRODUCT_SUPPORT_MEDIUM
        }
        return options.firstOrNull { it.kind == SupportTierKind.ONE_TIME }?.productId
            ?: options.first().productId
    }

    fun buildManageSubscriptionUrl(packageName: String, productId: String = PRODUCT_SUPPORT_MONTHLY): String {
        val encodedSku = Uri.encode(productId)
        val encodedPkg = Uri.encode(packageName)
        return "https://play.google.com/store/account/subscriptions?sku=$encodedSku&package=$encodedPkg"
    }
}
