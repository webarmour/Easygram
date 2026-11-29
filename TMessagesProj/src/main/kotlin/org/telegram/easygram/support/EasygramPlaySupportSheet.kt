/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.support

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.android.billingclient.api.ProductDetails
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/**
 * Voluntary "Support development" sheet backed by Google Play Billing for Play Store builds.
 */
class EasygramPlaySupportSheet private constructor(
    private val parentFragment: BaseFragment,
    private val activity: Activity,
    private val themeResourcesProvider: Theme.ResourcesProvider?
) : BottomSheet(activity, false, themeResourcesProvider), EasygramPlaySupportBilling.Listener {

    private val billing = EasygramPlaySupportBilling(activity, this)

    private val optionsContainer: LinearLayout
    private val loadingContainer: FrameLayout
    private val errorContainer: LinearLayout
    private val errorTextView: TextView
    private val retryButton: ButtonWithCounterView
    private val actionButton: ButtonWithCounterView
    private val footerTextView: TextView

    private val optionViews = LinkedHashMap<String, OptionCardView>()
    private var options: List<EasygramSupportProducts.SupportOption> = emptyList()
    private var detailsById: Map<String, ProductDetails> = emptyMap()
    private var selectedProductId: String? = null
    private var purchaseInProgress = false
    private var dismissed = false

    init {
        fixNavigationBar()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scrollView = object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                var maxHeight = (AndroidUtilities.displaySize.y * 0.68f).toInt()
                if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                    maxHeight = minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
                }
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                )
            }
        }
        scrollView.isVerticalScrollBarEnabled = false

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(12f), dp(20f), dp(8f))
        }
        scrollView.addView(
            content,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat())
        )
        root.addView(
            scrollView,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        )

        // Heart badge matching the Settings entry icon colors
        val badge = FrameLayout(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFF06292.toInt(), 0xFFD81B60.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
            }
        }
        val heartIcon = ImageView(activity).apply {
            setImageResource(R.drawable.settings_support_heart)
            colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.MULTIPLY)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        badge.addView(heartIcon, LayoutHelper.createFrame(32, 32, Gravity.CENTER))
        content.addView(
            badge,
            LayoutHelper.createLinear(64, 64, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 14)
        )

        val titleView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, themeResourcesProvider))
            gravity = Gravity.CENTER
            text = LocaleController.getString(R.string.EasygramPlaySupportTitle)
        }
        content.addView(
            titleView,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 8f)
        )

        val descriptionView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(Theme.getColor(Theme.key_dialogTextGray3, themeResourcesProvider))
            gravity = Gravity.CENTER
            text = LocaleController.getString(R.string.EasygramPlaySupportDescription)
        }
        content.addView(
            descriptionView,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, 0f, 4f, 16f)
        )

        loadingContainer = FrameLayout(activity).apply {
            val progressView = RadialProgressView(activity, themeResourcesProvider)
            addView(progressView, LayoutHelper.createFrame(40, 40, Gravity.CENTER))
        }
        content.addView(
            loadingContainer,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 112)
        )

        errorContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(8f), dp(12f), dp(8f), dp(12f))
        }
        errorTextView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(Theme.getColor(Theme.key_dialogTextGray3, themeResourcesProvider))
            gravity = Gravity.CENTER
        }
        errorContainer.addView(
            errorTextView,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 14f)
        )
        retryButton = ButtonWithCounterView(activity, true, themeResourcesProvider).apply {
            setRound()
            setText(LocaleController.getString(R.string.EasygramPlaySupportRetry), false)
            setOnClickListener {
                showLoadingState()
                billing.loadCatalog()
            }
        }
        errorContainer.addView(
            retryButton,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48)
        )
        content.addView(
            errorContainer,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        )

        optionsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        content.addView(
            optionsContainer,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        )

        actionButton = ButtonWithCounterView(activity, true, themeResourcesProvider).apply {
            setRound()
            visibility = View.GONE
            setOnClickListener { onPrimaryActionClicked() }
        }
        root.addView(
            actionButton,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 20f, 8f, 20f, 0f)
        )

        footerTextView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            setTextColor(Theme.getColor(Theme.key_dialogTextGray3, themeResourcesProvider))
            gravity = Gravity.CENTER
            text = LocaleController.getString(R.string.EasygramPlaySupportFooter)
            visibility = View.GONE
        }
        root.addView(
            footerTextView,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 10f, 24f, 14f)
        )

        setCustomView(root)
        showLoadingState()
        billing.loadCatalog()
    }

    override fun dismissInternal() {
        dismissed = true
        billing.destroy()
        super.dismissInternal()
    }

    private fun showLoadingState() {
        loadingContainer.visibility = View.VISIBLE
        errorContainer.visibility = View.GONE
        optionsContainer.visibility = View.GONE
        actionButton.visibility = View.GONE
        footerTextView.visibility = View.GONE
    }

    private fun showErrorState(message: String) {
        loadingContainer.visibility = View.GONE
        optionsContainer.visibility = View.GONE
        actionButton.visibility = View.GONE
        footerTextView.visibility = View.GONE
        errorTextView.text = message
        errorContainer.visibility = View.VISIBLE
    }

    override fun onCatalogLoaded(
        options: List<EasygramSupportProducts.SupportOption>,
        detailsById: Map<String, ProductDetails>,
        hasActiveSubscription: Boolean
    ) {
        if (dismissed) return
        this.options = options
        this.detailsById = detailsById

        if (options.isEmpty()) {
            showErrorState(LocaleController.getString(R.string.EasygramPlaySupportUnavailable))
            return
        }

        loadingContainer.visibility = View.GONE
        errorContainer.visibility = View.GONE
        optionsContainer.visibility = View.VISIBLE
        actionButton.visibility = View.VISIBLE
        footerTextView.visibility = View.VISIBLE

        optionsContainer.removeAllViews()
        optionViews.clear()

        val oneTime = options.filter { it.kind == EasygramSupportProducts.SupportTierKind.ONE_TIME }
        val subscriptions = options.filter { it.kind == EasygramSupportProducts.SupportTierKind.SUBSCRIPTION }

        if (oneTime.isNotEmpty()) {
            optionsContainer.addView(
                createSectionHeader(LocaleController.getString(R.string.EasygramPlaySupportOneTimeHeader)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, 0f, 4f, 8f)
            )
            for (option in oneTime) {
                val card = OptionCardView(
                    context = activity,
                    title = titleForProduct(option.productId),
                    subtitle = null,
                    priceText = option.formattedPrice,
                    badgeText = null,
                    resourcesProvider = themeResourcesProvider
                )
                card.setOnClickListener {
                    if (!purchaseInProgress) {
                        selectOption(option.productId)
                    }
                }
                optionViews[option.productId] = card
                optionsContainer.addView(
                    card,
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 8f)
                )
            }
        }

        if (subscriptions.isNotEmpty()) {
            val topMargin = if (oneTime.isNotEmpty()) 8f else 0f
            optionsContainer.addView(
                createSectionHeader(LocaleController.getString(R.string.EasygramPlaySupportMonthlyHeader)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, topMargin, 4f, 8f)
            )
            for (option in subscriptions) {
                val subtitle = if (option.isActiveSubscription) {
                    LocaleController.getString(R.string.EasygramPlaySupportActiveSubInfo)
                } else {
                    LocaleController.getString(R.string.EasygramPlaySupportMonthlyInfo)
                }
                val badge = if (option.isActiveSubscription) {
                    LocaleController.getString(R.string.EasygramPlaySupportActiveBadge)
                } else {
                    null
                }
                val priceLabel = LocaleController.formatString(
                    R.string.EasygramPlaySupportPerMonth,
                    option.formattedPrice
                )
                val card = OptionCardView(
                    context = activity,
                    title = titleForProduct(option.productId),
                    subtitle = subtitle,
                    priceText = priceLabel,
                    badgeText = badge,
                    resourcesProvider = themeResourcesProvider
                )
                card.setOnClickListener {
                    if (!purchaseInProgress) {
                        selectOption(option.productId)
                    }
                }
                optionViews[option.productId] = card
                optionsContainer.addView(
                    card,
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 8f)
                )
            }
        }

        val initialSelection = selectedProductId?.takeIf { id -> options.any { it.productId == id } }
            ?: EasygramSupportProducts.pickDefaultSelection(options)
        if (initialSelection != null) {
            selectOption(initialSelection, animated = false)
        }
    }

    override fun onCatalogFailed(billingUnavailable: Boolean) {
        if (dismissed) return
        showErrorState(LocaleController.getString(R.string.EasygramPlaySupportUnavailable))
    }

    override fun onPurchaseCompleted(isSubscription: Boolean) {
        if (dismissed) return
        setPurchaseBusy(false)
        dismiss()
        if (BulletinFactory.canShowBulletin(parentFragment)) {
            val heartDrawable = ContextCompat.getDrawable(activity, R.drawable.settings_support_heart)?.mutate()
            if (heartDrawable != null) {
                BulletinFactory.of(parentFragment).createSimpleBulletin(
                    heartDrawable,
                    LocaleController.getString(R.string.EasygramPlaySupportThanksTitle),
                    LocaleController.getString(R.string.EasygramPlaySupportThanksSubtitle)
                ).show()
            } else {
                BulletinFactory.of(parentFragment).createSimpleBulletin(
                    LocaleController.getString(R.string.EasygramPlaySupportThanksTitle),
                    LocaleController.getString(R.string.EasygramPlaySupportThanksSubtitle)
                ).show()
            }
        }
    }

    override fun onPurchasePending() {
        if (dismissed) return
        setPurchaseBusy(false)
        if (container != null) {
            val infoDrawable = ContextCompat.getDrawable(activity, R.drawable.msg_info)?.mutate()
            if (infoDrawable != null) {
                BulletinFactory.of(container, themeResourcesProvider).createSimpleBulletin(
                    infoDrawable,
                    LocaleController.getString(R.string.EasygramPlaySupportPending)
                ).show()
            }
        }
    }

    override fun onPurchaseCanceled() {
        if (dismissed) return
        setPurchaseBusy(false)
    }

    override fun onPurchaseFailed(alreadyOwned: Boolean) {
        if (dismissed) return
        setPurchaseBusy(false)
        if (alreadyOwned) {
            billing.loadCatalog()
            if (container != null) {
                val infoDrawable = ContextCompat.getDrawable(activity, R.drawable.msg_info)?.mutate()
                if (infoDrawable != null) {
                    BulletinFactory.of(container, themeResourcesProvider).createSimpleBulletin(
                        infoDrawable,
                        LocaleController.getString(R.string.EasygramPlaySupportAlreadySubscribed)
                    ).show()
                }
            }
        } else if (container != null) {
            BulletinFactory.of(container, themeResourcesProvider).createErrorBulletin(
                LocaleController.getString(R.string.EasygramPlaySupportError)
            ).show()
        }
    }

    private fun selectOption(productId: String, animated: Boolean = true) {
        selectedProductId = productId
        for ((id, view) in optionViews) {
            view.setSelectedState(id == productId)
        }
        val selected = options.firstOrNull { it.productId == productId } ?: return
        val buttonLabel = when {
            selected.kind == EasygramSupportProducts.SupportTierKind.SUBSCRIPTION && selected.isActiveSubscription ->
                LocaleController.getString(R.string.EasygramPlaySupportManageSubscription)
            selected.kind == EasygramSupportProducts.SupportTierKind.SUBSCRIPTION ->
                LocaleController.formatString(
                    R.string.EasygramPlaySupportSubscribeButton,
                    LocaleController.formatString(R.string.EasygramPlaySupportPerMonth, selected.formattedPrice)
                )
            else ->
                LocaleController.formatString(
                    R.string.EasygramPlaySupportButton,
                    selected.formattedPrice
                )
        }
        actionButton.setText(buttonLabel, animated)
    }

    private fun onPrimaryActionClicked() {
        if (purchaseInProgress || dismissed) return
        val selectedId = selectedProductId ?: return
        val option = options.firstOrNull { it.productId == selectedId } ?: return

        if (option.kind == EasygramSupportProducts.SupportTierKind.SUBSCRIPTION && option.isActiveSubscription) {
            openManageSubscription(option.productId)
            return
        }

        val details = detailsById[selectedId] ?: return
        setPurchaseBusy(true)
        val launched = billing.launchPurchase(activity, details, option.offerToken)
        if (!launched) {
            setPurchaseBusy(false)
            if (container != null) {
                BulletinFactory.of(container, themeResourcesProvider).createErrorBulletin(
                    LocaleController.getString(R.string.EasygramPlaySupportError)
                ).show()
            }
        }
    }

    private fun openManageSubscription(productId: String) {
        val url = EasygramSupportProducts.buildManageSubscriptionUrl(activity.packageName, productId)
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            if (container != null) {
                BulletinFactory.of(container, themeResourcesProvider).createErrorBulletin(
                    LocaleController.getString(R.string.EasygramPlaySupportUnavailable)
                ).show()
            }
        }
    }

    private fun setPurchaseBusy(busy: Boolean) {
        purchaseInProgress = busy
        actionButton.setLoading(busy)
    }

    private fun createSectionHeader(title: String): TextView = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        typeface = AndroidUtilities.bold()
        setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, themeResourcesProvider))
        gravity = if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
        text = title
    }

    private fun titleForProduct(productId: String): String = when (productId) {
        EasygramSupportProducts.PRODUCT_SUPPORT_SMALL ->
            LocaleController.getString(R.string.EasygramPlaySupportTierSmall)
        EasygramSupportProducts.PRODUCT_SUPPORT_MEDIUM ->
            LocaleController.getString(R.string.EasygramPlaySupportTierMedium)
        EasygramSupportProducts.PRODUCT_SUPPORT_LARGE ->
            LocaleController.getString(R.string.EasygramPlaySupportTierLarge)
        EasygramSupportProducts.PRODUCT_SUPPORT_MONTHLY ->
            LocaleController.getString(R.string.EasygramPlaySupportTierMonthly)
        else -> productId
    }

    private class OptionCardView(
        context: Context,
        title: String,
        subtitle: String?,
        priceText: String,
        badgeText: String?,
        private val resourcesProvider: Theme.ResourcesProvider?
    ) : LinearLayout(context) {

        private var selectedState = false
        private val titleView: TextView
        private val priceView: TextView

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
            isClickable = true
            isFocusable = true

            val textColumn = LinearLayout(context).apply {
                orientation = VERTICAL
            }

            val titleRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
            }

            titleView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                typeface = AndroidUtilities.bold()
                setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider))
                gravity = if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
                text = title
            }

            val badgeView = if (!badgeText.isNullOrEmpty()) {
                val accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
                TextView(context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                    typeface = AndroidUtilities.bold()
                    setTextColor(accent)
                    text = badgeText
                    setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6f).toFloat()
                        setColor(ColorUtils.setAlphaComponent(accent, 32))
                    }
                }
            } else {
                null
            }

            if (LocaleController.isRTL) {
                if (badgeView != null) {
                    titleRow.addView(
                        badgeView,
                        LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 0, 0, 8, 0)
                    )
                }
                titleRow.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
            } else {
                titleRow.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
                if (badgeView != null) {
                    titleRow.addView(
                        badgeView,
                        LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 8, 0, 0, 0)
                    )
                }
            }

            textColumn.addView(
                titleRow,
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
            )

            if (!subtitle.isNullOrEmpty()) {
                val subtitleView = TextView(context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
                    setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider))
                    gravity = if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
                    text = subtitle
                }
                textColumn.addView(
                    subtitleView,
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f)
                )
            }

            priceView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                typeface = AndroidUtilities.bold()
                setTextColor(Theme.getColor(Theme.key_dialogTextBlue2, resourcesProvider))
                maxLines = 1
                text = priceText
            }

            if (LocaleController.isRTL) {
                addView(priceView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 12f, 0f))
                addView(textColumn, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            } else {
                addView(textColumn, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
                addView(priceView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 12f, 0f, 0f, 0f))
            }

            applyCardBackground()
        }

        fun setSelectedState(selected: Boolean) {
            if (selectedState == selected) return
            selectedState = selected
            applyCardBackground()
        }

        private fun applyCardBackground() {
            val accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
            val normalFill = ColorUtils.setAlphaComponent(
                Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider),
                if (Theme.isCurrentThemeDark()) 16 else 10
            )
            val normalStroke = ColorUtils.setAlphaComponent(
                Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider),
                if (Theme.isCurrentThemeDark()) 28 else 22
            )
            val selectedFill = ColorUtils.setAlphaComponent(accent, if (Theme.isCurrentThemeDark()) 38 else 22)

            background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(if (selectedState) selectedFill else normalFill)
                setStroke(dp(if (selectedState) 2f else 1f), if (selectedState) accent else normalStroke)
            }
        }
    }

    companion object {
        @JvmStatic
        fun show(fragment: BaseFragment?, resourcesProvider: Theme.ResourcesProvider?) {
            val activity = fragment?.parentActivity ?: return
            if (activity.isFinishing || activity.isDestroyed) return
            val sheet = EasygramPlaySupportSheet(fragment, activity, resourcesProvider)
            fragment.showDialog(sheet)
        }
    }
}
