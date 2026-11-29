/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramSupportProductsTest {

    @Test
    fun `matches only Easygram support product IDs and ignores Telegram SKUs`() {
        assertTrue(EasygramSupportProducts.isSupportPurchase(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_SMALL)))
        assertTrue(EasygramSupportProducts.isOneTimeSupport(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_LARGE)))
        assertFalse(EasygramSupportProducts.isSubscriptionSupport(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM)))

        assertTrue(EasygramSupportProducts.isSupportPurchase(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY)))
        assertTrue(EasygramSupportProducts.isSubscriptionSupport(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY)))
        assertFalse(EasygramSupportProducts.isOneTimeSupport(listOf(EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY)))

        assertFalse(EasygramSupportProducts.isSupportPurchase(listOf("telegram_premium")))
        assertFalse(EasygramSupportProducts.isSupportPurchase(listOf("stars_100")))
        assertFalse(EasygramSupportProducts.isSupportPurchase(emptyList()))
        assertFalse(EasygramSupportProducts.isSupportPurchase(null))
    }

    @Test
    fun `selectBestSubscriptionOffer prefers base plan without offerId and skips invalid entries`() {
        val offers = listOf(
            EasygramSupportProducts.OfferCandidate("", null, "$3.00", "P1M"),
            EasygramSupportProducts.OfferCandidate("promo-token", "promo_1", "$1.50", "P1M"),
            EasygramSupportProducts.OfferCandidate("base-token", null, "$3.00", "P1M")
        )
        val picked = EasygramSupportProducts.selectBestSubscriptionOffer(offers)
        assertEquals("base-token", picked?.offerToken)
        assertEquals("$3.00", picked?.formattedPrice)
    }

    @Test
    fun `selectBestSubscriptionOffer falls back to tagged offer when no base plan exists`() {
        val offers = listOf(
            EasygramSupportProducts.OfferCandidate("tagged-token", "monthly_offer", "$3.00", "P1M")
        )
        val picked = EasygramSupportProducts.selectBestSubscriptionOffer(offers)
        assertEquals("tagged-token", picked?.offerToken)
        assertNull(EasygramSupportProducts.selectBestSubscriptionOffer(emptyList()))
    }

    @Test
    fun `sortOptions keeps small medium large then monthly order`() {
        val shuffled = listOf(
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY,
                EasygramSupportProducts.SupportTierKind.SUBSCRIPTION,
                "$3.00",
                offerToken = "tok"
            ),
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_LARGE,
                EasygramSupportProducts.SupportTierKind.ONE_TIME,
                "$10.00"
            ),
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_SMALL,
                EasygramSupportProducts.SupportTierKind.ONE_TIME,
                "$2.00"
            ),
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM,
                EasygramSupportProducts.SupportTierKind.ONE_TIME,
                "$5.00"
            )
        )
        val sortedIds = EasygramSupportProducts.sortOptions(shuffled).map { it.productId }
        assertEquals(
            listOf(
                EasygramSupportProducts.PRODUCT_SUPPORT_SMALL,
                EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM,
                EasygramSupportProducts.PRODUCT_SUPPORT_LARGE,
                EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY
            ),
            sortedIds
        )
    }

    @Test
    fun `pickDefaultSelection prefers medium one-time tier then first one-time then subscription`() {
        val all = listOf(
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_SMALL,
                EasygramSupportProducts.SupportTierKind.ONE_TIME,
                "$2.00"
            ),
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM,
                EasygramSupportProducts.SupportTierKind.ONE_TIME,
                "$5.00"
            ),
            EasygramSupportProducts.SupportOption(
                EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY,
                EasygramSupportProducts.SupportTierKind.SUBSCRIPTION,
                "$3.00"
            )
        )
        assertEquals(EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM, EasygramSupportProducts.pickDefaultSelection(all))

        val onlySmallAndSub = listOf(all[0], all[2])
        assertEquals(EasygramSupportProducts.PRODUCT_SUPPORT_SMALL, EasygramSupportProducts.pickDefaultSelection(onlySmallAndSub))

        val onlySub = listOf(all[2])
        assertEquals(EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY, EasygramSupportProducts.pickDefaultSelection(onlySub))
        assertNull(EasygramSupportProducts.pickDefaultSelection(emptyList()))
    }
}
