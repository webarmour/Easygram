/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.support

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import org.telegram.easygram.network.EasygramNetworkController
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Isolated Google Play Billing client for voluntary Easygram development support.
 *
 * Strictly filters all purchase callbacks and queries to [EasygramSupportProducts.ALL_PRODUCT_IDS]
 * so it never interferes with Telegram's own [org.telegram.messenger.BillingController].
 */
class EasygramPlaySupportBilling(
    context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onCatalogLoaded(
            options: List<EasygramSupportProducts.SupportOption>,
            detailsById: Map<String, ProductDetails>,
            hasActiveSubscription: Boolean
        )

        fun onCatalogFailed(billingUnavailable: Boolean)
        fun onPurchaseCompleted(isSubscription: Boolean)
        fun onPurchasePending()
        fun onPurchaseCanceled()
        fun onPurchaseFailed(alreadyOwned: Boolean)
    }

    private val appContext = context.applicationContext
    private val destroyed = AtomicBoolean(false)
    private val connecting = AtomicBoolean(false)

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        if (destroyed.get()) return@PurchasesUpdatedListener
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases.isNullOrEmpty()) {
                    AndroidUtilities.runOnUIThread {
                        if (!destroyed.get()) listener.onPurchaseCanceled()
                    }
                    return@PurchasesUpdatedListener
                }
                val supportPurchases = purchases.filter { EasygramSupportProducts.isSupportPurchase(it.products) }
                if (supportPurchases.isEmpty()) {
                    return@PurchasesUpdatedListener
                }
                for (purchase in supportPurchases) {
                    handlePurchase(purchase, notifyUi = true)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                AndroidUtilities.runOnUIThread {
                    if (!destroyed.get()) listener.onPurchaseCanceled()
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                reconcileActivePurchases()
                AndroidUtilities.runOnUIThread {
                    if (!destroyed.get()) listener.onPurchaseFailed(alreadyOwned = true)
                }
            }
            else -> {
                FileLog.d("EasygramPlaySupportBilling: purchase error ${billingResult.responseCode} ${billingResult.debugMessage}")
                AndroidUtilities.runOnUIThread {
                    if (!destroyed.get()) listener.onPurchaseFailed(alreadyOwned = false)
                }
            }
        }
    }

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(purchasesUpdatedListener)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .enableAutoServiceReconnection()
        .build()

    fun loadCatalog() {
        if (destroyed.get()) return
        if (billingClient.isReady) {
            queryCatalogAndState()
            return
        }
        if (!connecting.compareAndSet(false, true)) {
            return
        }
        try {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    connecting.set(false)
                    if (destroyed.get()) return
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryCatalogAndState()
                    } else {
                        val unavailable = billingResult.responseCode == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ||
                            billingResult.responseCode == BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED
                        FileLog.d("EasygramPlaySupportBilling: setup failed ${billingResult.responseCode} ${billingResult.debugMessage}")
                        AndroidUtilities.runOnUIThread {
                            if (!destroyed.get()) listener.onCatalogFailed(unavailable)
                        }
                    }
                }

                override fun onBillingServiceDisconnected() {
                    connecting.set(false)
                }
            })
        } catch (e: Throwable) {
            connecting.set(false)
            FileLog.e(e)
            AndroidUtilities.runOnUIThread {
                if (!destroyed.get()) listener.onCatalogFailed(billingUnavailable = true)
            }
        }
    }

    fun launchPurchase(
        activity: Activity,
        details: ProductDetails,
        offerToken: String?
    ): Boolean {
        if (destroyed.get() || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        if (!billingClient.isReady) {
            return false
        }
        val paramsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
        if (!offerToken.isNullOrEmpty()) {
            paramsBuilder.setOfferToken(offerToken)
        }
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(paramsBuilder.build()))
            .build()
        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            FileLog.d("EasygramPlaySupportBilling: launchBillingFlow failed ${result.responseCode} ${result.debugMessage}")
            return false
        }
        return true
    }

    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        try {
            billingClient.endConnection()
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun queryCatalogAndState() {
        val pendingCalls = AtomicInteger(4)
        val detailsById = ConcurrentHashMap<String, ProductDetails>()
        val activeSubsFlag = AtomicBoolean(false)
        val anyOk = AtomicBoolean(false)

        fun onStepDone() {
            if (pendingCalls.decrementAndGet() != 0 || destroyed.get()) return
            val activeSub = activeSubsFlag.get()
            val options = buildOptions(detailsById, activeSub)
            AndroidUtilities.runOnUIThread {
                if (destroyed.get()) return@runOnUIThread
                if (options.isEmpty() && !anyOk.get()) {
                    listener.onCatalogFailed(billingUnavailable = false)
                } else {
                    listener.onCatalogLoaded(options, HashMap(detailsById), activeSub)
                }
            }
        }

        // 1. Query one-time products
        val inappProducts = EasygramSupportProducts.ONE_TIME_PRODUCT_IDS.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(inappProducts).build()
        ) { result, queryResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                anyOk.set(true)
                for (details in queryResult.productDetailsList) {
                    detailsById[details.productId] = details
                }
            } else {
                FileLog.d("EasygramPlaySupportBilling: INAPP query failed ${result.responseCode} ${result.debugMessage}")
            }
            onStepDone()
        }

        // 2. Query monthly subscription product
        val subsProducts = EasygramSupportProducts.SUBSCRIPTION_PRODUCT_IDS.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(subsProducts).build()
        ) { result, queryResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                anyOk.set(true)
                for (details in queryResult.productDetailsList) {
                    detailsById[details.productId] = details
                }
            } else {
                FileLog.d("EasygramPlaySupportBilling: SUBS query failed ${result.responseCode} ${result.debugMessage}")
            }
            onStepDone()
        }

        // 3. Reconcile any unconsumed one-time support purchases
        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                for (purchase in purchases) {
                    if (EasygramSupportProducts.isOneTimeSupport(purchase.products)) {
                        handlePurchase(purchase, notifyUi = false)
                    }
                }
            }
            onStepDone()
        }

        // 4. Query active monthly support subscriptions and acknowledge if needed
        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                var activeSubPurchase: Purchase? = null
                for (purchase in purchases) {
                    if (EasygramSupportProducts.isSubscriptionSupport(purchase.products) &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        activeSubsFlag.set(true)
                        if (activeSubPurchase == null) {
                            activeSubPurchase = purchase
                        }
                        if (!purchase.isAcknowledged) {
                            handlePurchase(purchase, notifyUi = false)
                        }
                    }
                }
                EasygramNetworkController.updatePlaySubscriptionProof(
                    activeSubPurchase?.originalJson,
                    activeSubPurchase?.signature,
                )
            }
            onStepDone()
        }
    }

    private fun reconcileActivePurchases() {
        if (destroyed.get() || !billingClient.isReady) return
        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                for (purchase in purchases) {
                    if (EasygramSupportProducts.isOneTimeSupport(purchase.products)) {
                        handlePurchase(purchase, notifyUi = false)
                    }
                }
            }
        }
        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                var activeSubPurchase: Purchase? = null
                for (purchase in purchases) {
                    if (EasygramSupportProducts.isSubscriptionSupport(purchase.products) &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        if (activeSubPurchase == null) {
                            activeSubPurchase = purchase
                        }
                        if (!purchase.isAcknowledged) {
                            handlePurchase(purchase, notifyUi = false)
                        }
                    }
                }
                EasygramNetworkController.updatePlaySubscriptionProof(
                    activeSubPurchase?.originalJson,
                    activeSubPurchase?.signature,
                )
            }
        }
    }

    private fun handlePurchase(purchase: Purchase, notifyUi: Boolean) {
        if (!EasygramSupportProducts.isSupportPurchase(purchase.products)) {
            return
        }
        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
            if (notifyUi) {
                AndroidUtilities.runOnUIThread {
                    if (!destroyed.get()) listener.onPurchasePending()
                }
            }
            return
        }
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
            return
        }
        val token = purchase.purchaseToken
        if (token.isEmpty() || !processingTokens.add(token)) {
            return
        }
        val isSubscription = EasygramSupportProducts.isSubscriptionSupport(purchase.products)
        if (isSubscription) {
            EasygramNetworkController.updatePlaySubscriptionProof(
                purchase.originalJson,
                purchase.signature,
            )
            if (purchase.isAcknowledged) {
                processingTokens.remove(token)
                if (notifyUi) {
                    AndroidUtilities.runOnUIThread {
                        if (!destroyed.get()) listener.onPurchaseCompleted(isSubscription = true)
                    }
                }
                return
            }
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(token)
                .build()
            billingClient.acknowledgePurchase(ackParams) { ackResult ->
                processingTokens.remove(token)
                val ok = ackResult.responseCode == BillingClient.BillingResponseCode.OK
                if (!ok) {
                    FileLog.d("EasygramPlaySupportBilling: acknowledge failed ${ackResult.responseCode} ${ackResult.debugMessage}")
                }
                if (notifyUi) {
                    AndroidUtilities.runOnUIThread {
                        if (!destroyed.get()) {
                            if (ok) {
                                listener.onPurchaseCompleted(isSubscription = true)
                            } else {
                                listener.onPurchaseFailed(alreadyOwned = false)
                            }
                        }
                    }
                }
            }
        } else {
            val consumeParams = ConsumeParams.newBuilder()
                .setPurchaseToken(token)
                .build()
            billingClient.consumeAsync(consumeParams) { consumeResult, _ ->
                processingTokens.remove(token)
                val ok = consumeResult.responseCode == BillingClient.BillingResponseCode.OK
                if (!ok) {
                    FileLog.d("EasygramPlaySupportBilling: consume failed ${consumeResult.responseCode} ${consumeResult.debugMessage}")
                }
                if (notifyUi) {
                    AndroidUtilities.runOnUIThread {
                        if (!destroyed.get()) {
                            if (ok) {
                                listener.onPurchaseCompleted(isSubscription = false)
                            } else {
                                listener.onPurchaseFailed(alreadyOwned = false)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildOptions(
        detailsById: Map<String, ProductDetails>,
        hasActiveSubscription: Boolean
    ): List<EasygramSupportProducts.SupportOption> {
        val result = ArrayList<EasygramSupportProducts.SupportOption>(4)
        for (id in EasygramSupportProducts.ONE_TIME_PRODUCT_IDS) {
            val details = detailsById[id] ?: continue
            val price = details.oneTimePurchaseOfferDetails?.formattedPrice
            if (!price.isNullOrBlank()) {
                result.add(
                    EasygramSupportProducts.SupportOption(
                        productId = id,
                        kind = EasygramSupportProducts.SupportTierKind.ONE_TIME,
                        formattedPrice = price
                    )
                )
            }
        }
        for (id in EasygramSupportProducts.SUBSCRIPTION_PRODUCT_IDS) {
            val details = detailsById[id] ?: continue
            val offerCandidates = details.subscriptionOfferDetails.orEmpty().mapNotNull { offer ->
                val phases = offer.pricingPhases.pricingPhaseList
                val recurringPhase = phases.lastOrNull() ?: return@mapNotNull null
                EasygramSupportProducts.OfferCandidate(
                    offerToken = offer.offerToken,
                    offerId = offer.offerId,
                    formattedPrice = recurringPhase.formattedPrice,
                    billingPeriod = recurringPhase.billingPeriod
                )
            }
            val best = EasygramSupportProducts.selectBestSubscriptionOffer(offerCandidates) ?: continue
            result.add(
                EasygramSupportProducts.SupportOption(
                    productId = id,
                    kind = EasygramSupportProducts.SupportTierKind.SUBSCRIPTION,
                    formattedPrice = best.formattedPrice,
                    offerToken = best.offerToken,
                    isActiveSubscription = hasActiveSubscription
                )
            )
        }
        return EasygramSupportProducts.sortOptions(result)
    }

    companion object {
        private val processingTokens: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val startupReconciled = AtomicBoolean(false)

        /**
         * Silently consumes/acknowledges any unfinalized Easygram support purchases after app restart
         * (for example, if a pending payment cleared or the app closed mid-purchase), then disconnects.
         */
        @JvmStatic
        fun reconcilePendingPurchases(context: Context) {
            if (!startupReconciled.compareAndSet(false, true)) return
            val appContext = context.applicationContext ?: return
            val client = BillingClient.newBuilder(appContext)
                .setListener { _, _ -> }
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build()
                )
                .build()

            val closed = AtomicBoolean(false)
            fun closeClient() {
                if (closed.compareAndSet(false, true)) {
                    try {
                        client.endConnection()
                    } catch (_: Throwable) {
                    }
                }
            }

            try {
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                            closeClient()
                            return
                        }
                        val remaining = AtomicInteger(2)
                        fun finishOne() {
                            if (remaining.decrementAndGet() <= 0) {
                                closeClient()
                            }
                        }

                        client.queryPurchasesAsync(
                            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
                        ) { res, purchases ->
                            if (res.responseCode == BillingClient.BillingResponseCode.OK) {
                                val toConsume = purchases.filter {
                                    EasygramSupportProducts.isOneTimeSupport(it.products) &&
                                        it.purchaseState == Purchase.PurchaseState.PURCHASED
                                }
                                for (purchase in toConsume) {
                                    val token = purchase.purchaseToken
                                    if (!token.isNullOrEmpty() && processingTokens.add(token)) {
                                        remaining.incrementAndGet()
                                        client.consumeAsync(
                                            ConsumeParams.newBuilder().setPurchaseToken(token).build()
                                        ) { _, _ ->
                                            processingTokens.remove(token)
                                            finishOne()
                                        }
                                    }
                                }
                            }
                            finishOne()
                        }

                        client.queryPurchasesAsync(
                            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                        ) { res, purchases ->
                            if (res.responseCode == BillingClient.BillingResponseCode.OK) {
                                val toAck = purchases.filter {
                                    EasygramSupportProducts.isSubscriptionSupport(it.products) &&
                                        it.purchaseState == Purchase.PurchaseState.PURCHASED &&
                                        !it.isAcknowledged
                                }
                                for (purchase in toAck) {
                                    val token = purchase.purchaseToken
                                    if (!token.isNullOrEmpty() && processingTokens.add(token)) {
                                        remaining.incrementAndGet()
                                        client.acknowledgePurchase(
                                            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
                                        ) {
                                            processingTokens.remove(token)
                                            finishOne()
                                        }
                                    }
                                }
                            }
                            finishOne()
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        closeClient()
                    }
                })
            } catch (e: Throwable) {
                FileLog.e(e)
                closeClient()
            }
        }
    }
}
