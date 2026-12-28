/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DefaultItemAnimator
import android.widget.FrameLayout
import org.telegram.easygram.core.EasygramBuild
import org.telegram.easygram.network.EasygramNetworkConfig
import org.telegram.easygram.network.EasygramNetworkController
import org.telegram.easygram.network.EasygramNetworkState
import org.telegram.easygram.network.EasygramNetworkTier
import org.telegram.easygram.network.EasygramSubscriptionAuthHelper
import org.telegram.easygram.support.EasygramPlaySupportBilling
import org.telegram.easygram.support.EasygramSupportProducts
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView
import org.telegram.ui.ProxyListActivity
import com.android.billingclient.api.ProductDetails

/**
 * Settings → Network Settings (`Настройки сети`):
 * - Main toggle for EasyGram's built-in TLS network channel;
 * - Automatic standby/bypass toggle & live warning when an external VPN is active on the device;
 * - Basic (free text + avatars/stickers) vs Full Media (150 ₽/mo Boosty on standalone, Play Billing on Play Store);
 * - Quick link to manual MTProto / SOCKS5 proxies (`ProxyListActivity`).
 */
class EasygramNetworkSettingsActivity : BaseFragment(), EasygramNetworkController.StateListener {

    private var listView: UniversalRecyclerView? = null
    private var checkingSubscription = false
    private var silentCheckInFlight = false
    private var playBillingReconciler: EasygramPlaySupportBilling? = null

    @Suppress("DEPRECATION")
    override fun useSimpleActionBar(): Boolean = true

    override fun isSupportEdgeToEdge(): Boolean = true

    override fun getListViewForSimpleGlass(): RecyclerListView? = listView

    override fun onFragmentCreate(): Boolean {
        EasygramNetworkController.addListener(this)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        EasygramNetworkController.removeListener(this)
        playBillingReconciler?.destroy()
        playBillingReconciler = null
        super.onFragmentDestroy()
    }

    override fun onResume() {
        super.onResume()
        EasygramNetworkController.refreshVpnAndRoutingState()
        listView?.adapter?.update(true)
        runSilentSubscriptionCheck()
    }

    override fun onEasygramNetworkStateChanged(state: EasygramNetworkState, tier: EasygramNetworkTier) {
        listView?.adapter?.update(true)
    }

    override fun createView(context: Context): View {
        setHasOwnBackground(true)
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back)
        simpleActionBar.setTitle(getString(R.string.EasygramNetworkTitle))
        simpleActionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val contentView = FrameLayout(context)
        val recyclerView = UniversalRecyclerView(
            this,
            { items, adapter -> fillItems(items, adapter) },
            { item, view, _, _, _ -> onItemClick(item, view) },
            null,
        )
        recyclerView.setSections()
        recyclerView.adapter.setApplyBackground(false)
        recyclerView.setSectionsDrawBackground(true)
        (recyclerView.itemAnimator as? DefaultItemAnimator)?.supportsChangeAnimations = false
        listView = recyclerView
        contentView.addView(
            recyclerView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        fragmentView = contentView
        return contentView
    }

    private fun fillItems(
        items: ArrayList<UItem>,
        @Suppress("UNUSED_PARAMETER") adapter: UniversalAdapter,
    ) {
        val enabled = EasygramNetworkController.isEnabled()
        val state = EasygramNetworkController.getState()
        val tier = EasygramNetworkController.getTier()
        val isPlayBuild = EasygramBuild.isPlayStore()

        // 1. Connection switch
        items.add(UItem.asHeader(getString(R.string.EasygramNetworkHeaderConnection)))
        items.add(ToggleCell.Factory.of(ID_TOGGLE_ENABLED, getString(R.string.EasygramNetworkUseToggle), enabled))

        val connectionNote = when {
            enabled && state == EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN ->
                getString(R.string.EasygramNetworkVpnBypassWarning)
            enabled && state == EasygramNetworkState.BYPASSED_BY_CUSTOM_PROXY ->
                getString(R.string.EasygramNetworkCustomProxyWarning)
            enabled && state == EasygramNetworkState.NOT_CONFIGURED ->
                getString(R.string.EasygramNetworkNotConfiguredWarning)
            else ->
                getString(R.string.EasygramNetworkConnectionInfo)
        }
        items.add(InfoShadowCell.Factory.of(SH_CONNECTION_INFO, connectionNote))

        // 2. Current status & access tier
        items.add(UItem.asHeader(getString(R.string.EasygramNetworkHeaderMode)))
        val statusText = when (state) {
            EasygramNetworkState.DISABLED -> getString(R.string.EasygramNetworkStatusOff)
            EasygramNetworkState.ACTIVE -> getString(R.string.EasygramNetworkStatusActive)
            EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN -> getString(R.string.EasygramNetworkStatusStandbyVpn)
            EasygramNetworkState.BYPASSED_BY_CUSTOM_PROXY -> getString(R.string.EasygramNetworkStatusStandbyProxy)
            EasygramNetworkState.NOT_CONFIGURED -> getString(R.string.EasygramNetworkStatusNotConfigured)
        }
        items.add(StatusValueCell.Factory.of(ID_STATUS_INFO, getString(R.string.EasygramNetworkStatusRow), statusText))

        val planText = when (tier) {
            EasygramNetworkTier.PLUS -> getString(R.string.EasygramNetworkPlanPlus)
            EasygramNetworkTier.FREE -> getString(R.string.EasygramNetworkPlanFree)
        }
        items.add(StatusValueCell.Factory.of(ID_PLAN_INFO, getString(R.string.EasygramNetworkCurrentPlan), planText))

        val modeInfo = if (tier == EasygramNetworkTier.PLUS) {
            getString(R.string.EasygramNetworkModePlusInfo)
        } else {
            getString(R.string.EasygramNetworkModeFreeInfo)
        }
        items.add(InfoShadowCell.Factory.of(SH_MODE_INFO, modeInfo))

        // 3. Subscription / Boosty / Google Play unlock card
        items.add(UItem.asHeader(getString(R.string.EasygramNetworkHeaderUpgrade)))
        if (tier == EasygramNetworkTier.PLUS) {
            items.add(
                StaticAccentCell.Factory.of(
                    ID_SUBSCRIPTION_ACTIVE,
                    R.drawable.msg_select,
                    getString(R.string.EasygramNetworkSubscriptionActive),
                )
            )
            items.add(
                UItem.asButton(
                    ID_MANAGE_SUBSCRIPTION,
                    R.drawable.msg_openin,
                    getString(R.string.EasygramNetworkManageSubscription),
                )
            )
            items.add(
                InfoShadowCell.Factory.of(
                    SH_UPGRADE_INFO,
                    getString(R.string.EasygramNetworkSubscriptionActiveInfo),
                )
            )
        } else {
            if (isPlayBuild) {
                items.add(
                    UItem.asButton(
                        ID_PLAY_SUBSCRIBE,
                        R.drawable.msg_premium_normal,
                        getString(R.string.EasygramNetworkPlaySubscribe),
                    ).accent()
                )
            } else {
                items.add(
                    UItem.asButton(
                        ID_BOOSTY_STEP_1,
                        R.drawable.msg_premium_normal,
                        getString(R.string.EasygramNetworkBoostyStep1),
                    ).accent()
                )
            }
            items.add(
                CheckSubscriptionCell.Factory.of(
                    id = ID_CHECK_SUBSCRIPTION,
                    text = getString(R.string.EasygramNetworkCheckSubscription),
                    loading = checkingSubscription,
                )
            )
            items.add(
                InfoShadowCell.Factory.of(
                    SH_UPGRADE_INFO,
                    if (isPlayBuild) {
                        getString(R.string.EasygramNetworkPlayStepsInfo)
                    } else {
                        getString(R.string.EasygramNetworkBoostyStepsInfo)
                    },
                )
            )
        }

        // 4. Advanced: manual user proxies
        items.add(UItem.asHeader(getString(R.string.EasygramNetworkHeaderAdvanced)))
        items.add(
            UItem.asButton(
                ID_CUSTOM_PROXIES,
                R.drawable.outline_shield_plain_24,
                getString(R.string.EasygramNetworkCustomProxies),
            )
        )
        items.add(InfoShadowCell.Factory.of(SH_ADVANCED_INFO, getString(R.string.EasygramNetworkCustomProxiesInfo)))
    }

    private fun onItemClick(item: UItem, view: View?) {
        when (item.id) {
            ID_TOGGLE_ENABLED -> {
                val next = !EasygramNetworkController.isEnabled()
                val prevState = EasygramNetworkController.getState()
                (view as? TextCheckCell)?.setChecked(next)
                EasygramNetworkController.setEnabled(next)
                if (EasygramNetworkController.getState() == prevState) {
                    listView?.adapter?.update(true)
                }
                if (next && EasygramNetworkController.getState() == EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN) {
                    val icon = context?.let { ContextCompat.getDrawable(it, R.drawable.msg_info) }
                    BulletinFactory.of(this)
                        .createSimpleBulletin(
                            icon,
                            getString(R.string.EasygramNetworkVpnBypassBulletin),
                        )
                        .show()
                }
            }

            ID_BOOSTY_STEP_1 -> {
                val activity = parentActivity ?: return
                openBoostyInBrowser(activity, EasygramNetworkConfig.BOOSTY_SUBSCRIBE_URL)
            }

            ID_MANAGE_SUBSCRIPTION -> {
                val activity = parentActivity ?: return
                if (EasygramBuild.isPlayStore()) {
                    Browser.openUrl(activity, EasygramSupportProducts.buildManageSubscriptionUrl(activity.packageName))
                } else {
                    openBoostyInBrowser(activity, EasygramNetworkConfig.BOOSTY_MANAGE_SUBSCRIPTIONS_URL)
                }
            }

            ID_PLAY_SUBSCRIBE -> {
                ApplicationLoader.openEasygramSupport(this, resourceProvider)
            }

            ID_CHECK_SUBSCRIPTION -> {
                if (checkingSubscription) return
                runManualSubscriptionCheck(view)
            }

            ID_CUSTOM_PROXIES -> {
                presentFragment(ProxyListActivity())
            }
        }
    }

    private fun openBoostyInBrowser(activity: Activity, url: String) {
        val targetUri = Uri.parse(url)
        try {
            // Resolve the system default web browser using a generic HTTPS URI so Android
            // never routes Boosty checkout/settings URLs into the Boosty app (whose deep-link
            // handler fails on /purchase/... links).
            val browserProbe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val pm = activity.packageManager
            val resolvedDefault = pm.resolveActivity(browserProbe, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo
                ?.packageName
                ?.takeIf { pkg -> pkg != "android" && !pkg.contains("boosty", ignoreCase = true) }

            val browserPkg = resolvedDefault ?: pm.queryIntentActivities(browserProbe, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .firstOrNull { pkg -> pkg != "android" && !pkg.contains("boosty", ignoreCase = true) }

            if (browserPkg != null) {
                val intent = Intent(Intent.ACTION_VIEW, targetUri)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(browserPkg)
                activity.startActivity(intent)
                return
            }
        } catch (_: Throwable) {
        }
        // Fallback: Telegram's in-app browser with external app intents disabled.
        Browser.openUrl(activity, targetUri, true, false, false, null, null, false, true, false)
    }

    private fun runSilentSubscriptionCheck() {
        if (checkingSubscription || silentCheckInFlight) return
        silentCheckInFlight = true
        val proceedWithGatewayCheck = {
            EasygramSubscriptionAuthHelper.checkSubscriptionStatusWithGateway(forceRefresh = true) {
                silentCheckInFlight = false
                if (!isFinishing) {
                    listView?.adapter?.update(true)
                }
            }
        }
        if (EasygramBuild.isPlayStore()) {
            reconcilePlaySubscriptionSilently(onDone = proceedWithGatewayCheck)
        } else {
            proceedWithGatewayCheck()
        }
    }

    private fun runManualSubscriptionCheck(cellView: View?) {
        checkingSubscription = true
        (cellView as? CheckSubscriptionCell)?.setLoading(true)
        listView?.adapter?.update(false)

        val proceedWithGatewayCheck = {
            EasygramSubscriptionAuthHelper.checkSubscriptionStatusWithGateway(forceRefresh = true) { result ->
                if (isFinishing) return@checkSubscriptionStatusWithGateway
                checkingSubscription = false
                (cellView as? CheckSubscriptionCell)?.setLoading(false)
                listView?.adapter?.update(true)

                result.fold(
                    onSuccess = { tier ->
                        val iconRes = if (tier == EasygramNetworkTier.PLUS) {
                            R.drawable.proxy_check
                        } else {
                            R.drawable.msg_info
                        }
                        val icon = context?.let { ContextCompat.getDrawable(it, iconRes) }
                        when {
                            tier == EasygramNetworkTier.PLUS -> {
                                BulletinFactory.of(this)
                                    .createSimpleBulletin(icon, getString(R.string.EasygramNetworkCheckSuccessPlus))
                                    .show()
                            }
                            EasygramBuild.isPlayStore() -> {
                                BulletinFactory.of(this)
                                    .createSimpleBulletin(icon, getString(R.string.EasygramNetworkCheckStillFreePlay))
                                    .show()
                            }
                            else -> {
                                BulletinFactory.of(this)
                                    .createSimpleBulletin(
                                        icon,
                                        getString(R.string.EasygramNetworkCheckStillFree),
                                        getString(R.string.EasygramNetworkCheckStillFreeSub),
                                    )
                                    .show()
                            }
                        }
                    },
                    onFailure = {
                        val icon = context?.let { ContextCompat.getDrawable(it, R.drawable.msg_info) }
                        BulletinFactory.of(this)
                            .createSimpleBulletin(
                                icon,
                                getString(R.string.EasygramNetworkCheckError),
                            )
                            .show()
                    },
                )
            }
        }

        if (EasygramBuild.isPlayStore()) {
            reconcilePlaySubscriptionSilently(onDone = proceedWithGatewayCheck)
        } else {
            proceedWithGatewayCheck()
        }
    }

    private fun reconcilePlaySubscriptionSilently(onDone: (() -> Unit)? = null) {
        val ctx = context ?: ApplicationLoader.applicationContext ?: run {
            onDone?.invoke()
            return
        }
        playBillingReconciler?.destroy()
        val billing = EasygramPlaySupportBilling(ctx, object : EasygramPlaySupportBilling.Listener {
            override fun onCatalogLoaded(
                options: List<EasygramSupportProducts.SupportOption>,
                detailsById: Map<String, ProductDetails>,
                hasActiveSubscription: Boolean,
            ) {
                listView?.adapter?.update(true)
                onDone?.invoke()
            }

            override fun onCatalogFailed(billingUnavailable: Boolean) {
                onDone?.invoke()
            }

            override fun onPurchaseCompleted(isSubscription: Boolean) {
                listView?.adapter?.update(true)
            }

            override fun onPurchasePending() {}
            override fun onPurchaseCanceled() {}
            override fun onPurchaseFailed(alreadyOwned: Boolean) {}
        })
        playBillingReconciler = billing
        billing.loadCatalog()
    }

    private class ToggleCell {
        class Factory : UItem.UItemFactory<TextCheckCell>() {
            override fun createView(
                context: Context,
                listView: RecyclerListView?,
                currentAccount: Int,
                classGuid: Int,
                resourcesProvider: Theme.ResourcesProvider?,
            ): TextCheckCell = TextCheckCell(context, resourcesProvider)

            override fun bindView(
                view: View,
                item: UItem,
                divider: Boolean,
                adapter: UniversalAdapter,
                listView: UniversalRecyclerView,
            ) {
                val cell = view as TextCheckCell
                if (TextUtils.equals(cell.tag as? CharSequence, item.text)) {
                    cell.setChecked(item.checked)
                    cell.setDivider(divider)
                } else {
                    cell.tag = item.text
                    cell.setTextAndCheck(item.text, item.checked, divider)
                }
            }

            override fun equals(a: UItem, b: UItem): Boolean =
                a.viewType == b.viewType && a.id == b.id

            override fun contentsEquals(a: UItem, b: UItem): Boolean =
                a.checked == b.checked && TextUtils.equals(a.text, b.text)

            companion object {
                init {
                    setup(Factory())
                }

                fun of(id: Int, text: CharSequence, checked: Boolean): UItem =
                    UItem.ofFactory(Factory::class.java).apply {
                        this.id = id
                        this.text = text
                        this.checked = checked
                    }
            }
        }
    }

    private class StaticAccentCell {
        class Factory : UItem.UItemFactory<TextCell>() {
            override fun createView(
                context: Context,
                listView: RecyclerListView?,
                currentAccount: Int,
                classGuid: Int,
                resourcesProvider: Theme.ResourcesProvider?,
            ): TextCell = TextCell(context, resourcesProvider)

            override fun bindView(
                view: View,
                item: UItem,
                divider: Boolean,
                adapter: UniversalAdapter,
                listView: UniversalRecyclerView,
            ) {
                val cell = view as TextCell
                cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton)
                cell.setTextAndIcon(item.text, item.iconResId, divider)
            }

            override fun equals(a: UItem, b: UItem): Boolean =
                a.viewType == b.viewType && a.id == b.id

            override fun contentsEquals(a: UItem, b: UItem): Boolean =
                a.iconResId == b.iconResId && TextUtils.equals(a.text, b.text)

            companion object {
                init {
                    setup(Factory())
                }

                fun of(id: Int, iconResId: Int, text: CharSequence): UItem =
                    UItem.ofFactory(Factory::class.java).apply {
                        this.id = id
                        this.iconResId = iconResId
                        this.text = text
                    }
            }
        }
    }

    private class StatusValueCell {
        class Factory : UItem.UItemFactory<TextCell>() {
            override fun createView(
                context: Context,
                listView: RecyclerListView?,
                currentAccount: Int,
                classGuid: Int,
                resourcesProvider: Theme.ResourcesProvider?,
            ): TextCell = TextCell(context, resourcesProvider)

            override fun bindView(
                view: View,
                item: UItem,
                divider: Boolean,
                adapter: UniversalAdapter,
                listView: UniversalRecyclerView,
            ) {
                val cell = view as TextCell
                cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText)
                cell.setTextAndValue(item.text, item.textValue, true, divider)
            }

            override fun equals(a: UItem, b: UItem): Boolean =
                a.viewType == b.viewType && a.id == b.id

            override fun contentsEquals(a: UItem, b: UItem): Boolean =
                TextUtils.equals(a.text, b.text) && TextUtils.equals(a.textValue, b.textValue)

            companion object {
                init {
                    setup(Factory())
                }

                fun of(id: Int, title: CharSequence, value: CharSequence): UItem =
                    UItem.ofFactory(Factory::class.java).apply {
                        this.id = id
                        this.text = title
                        this.textValue = value
                    }
            }
        }
    }

    private class InfoShadowCell {
        class Factory : UItem.UItemFactory<TextInfoPrivacyCell>() {
            override fun createView(
                context: Context,
                listView: RecyclerListView?,
                currentAccount: Int,
                classGuid: Int,
                resourcesProvider: Theme.ResourcesProvider?,
            ): TextInfoPrivacyCell = TextInfoPrivacyCell(context, resourcesProvider)

            override fun bindView(
                view: View,
                item: UItem,
                divider: Boolean,
                adapter: UniversalAdapter,
                listView: UniversalRecyclerView,
            ) {
                (view as TextInfoPrivacyCell).setText(item.text)
            }

            override fun isShadow(): Boolean = true

            override fun isClickable(): Boolean = false

            override fun equals(a: UItem, b: UItem): Boolean =
                a.viewType == b.viewType && a.id == b.id

            override fun contentsEquals(a: UItem, b: UItem): Boolean =
                TextUtils.equals(a.text, b.text)

            companion object {
                init {
                    setup(Factory())
                }

                fun of(id: Int, text: CharSequence): UItem =
                    UItem.ofFactory(Factory::class.java).apply {
                        this.id = id
                        this.text = text
                    }
            }
        }
    }

    private class CheckSubscriptionCell(
        context: Context,
        resourcesProvider: Theme.ResourcesProvider?,
    ) : FrameLayout(context) {

        private val textCell = TextCell(context, resourcesProvider)
        private val progressView = RadialProgressView(context, resourcesProvider).apply {
            setSize(dp(22f))
            setStrokeWidth(2.4f)
            setProgressColorKey(Theme.key_windowBackgroundWhiteBlueText4)
            visibility = GONE
        }

        init {
            addView(
                textCell,
                LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()),
            )
            addView(
                progressView,
                LayoutHelper.createFrame(28, 28f, Gravity.CENTER, 0f, 0f, 0f, 0f),
            )
        }

        fun bind(text: CharSequence?, loading: Boolean, divider: Boolean) {
            textCell.setTextAndIcon(text, R.drawable.msg_retry, divider)
            setLoading(loading)
        }

        fun setLoading(loading: Boolean) {
            textCell.visibility = if (loading) INVISIBLE else VISIBLE
            progressView.visibility = if (loading) VISIBLE else GONE
        }

        class Factory : UItem.UItemFactory<CheckSubscriptionCell>() {
            override fun createView(
                context: Context,
                listView: RecyclerListView?,
                currentAccount: Int,
                classGuid: Int,
                resourcesProvider: Theme.ResourcesProvider?,
            ): CheckSubscriptionCell = CheckSubscriptionCell(context, resourcesProvider)

            override fun bindView(
                view: View,
                item: UItem,
                divider: Boolean,
                adapter: UniversalAdapter,
                listView: UniversalRecyclerView,
            ) {
                (view as CheckSubscriptionCell).bind(item.text, item.checked, divider)
            }

            override fun equals(a: UItem, b: UItem): Boolean =
                a.viewType == b.viewType && a.id == b.id

            override fun contentsEquals(a: UItem, b: UItem): Boolean =
                a.checked == b.checked && a.text == b.text

            companion object {
                init {
                    setup(Factory())
                }

                fun of(id: Int, text: CharSequence, loading: Boolean): UItem =
                    UItem.ofFactory(Factory::class.java).apply {
                        this.id = id
                        this.text = text
                        this.checked = loading
                    }
            }
        }
    }

    companion object {
        private const val ID_TOGGLE_ENABLED = 1
        private const val ID_STATUS_INFO = 3
        private const val ID_PLAN_INFO = 4
        private const val ID_BOOSTY_STEP_1 = 5
        private const val ID_SUBSCRIPTION_ACTIVE = 6
        private const val ID_PLAY_SUBSCRIBE = 7
        private const val ID_CHECK_SUBSCRIPTION = 8
        private const val ID_CUSTOM_PROXIES = 9
        private const val ID_MANAGE_SUBSCRIPTION = 10

        private const val SH_CONNECTION_INFO = -201
        private const val SH_MODE_INFO = -202
        private const val SH_UPGRADE_INFO = -203
        private const val SH_ADVANCED_INFO = -204
    }
}
