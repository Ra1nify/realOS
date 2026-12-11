package io.github.ra1nify.realos.xposed.hooks.wallet

import io.github.ra1nify.realos.xposed.symbol.AntiTearingCache
import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.ClassSymbol
import io.github.ra1nify.realos.xposed.symbol.ConstructorDescriptor
import io.github.ra1nify.realos.xposed.symbol.ConstructorSymbol
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldSymbol
import io.github.ra1nify.realos.xposed.symbol.JsonSymbol
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodSymbol
import io.github.ra1nify.realos.xposed.symbol.SymbolDescriptor
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wallet module symbol descriptors and status output.
 *
 * Descriptors only; live reflection handles are restored per process by
 * [WalletHandles]. No hardcoded obfuscated short names; all symbols are
 * resolved and validated by the resolver.
 */
data class WalletSymbols(
    val ruleVersion: Int = 1,
    val hostFingerprint: String = "",
    val finUINfcCardFaceViewClass: ClassDescriptor? = null,
    val setTitleVisibilityMethod: MethodDescriptor? = null,
    val setLogoVisibilityMethod: MethodDescriptor? = null,
    val setCardIconAndNameMethod: MethodDescriptor? = null,
    val showCardImgMethod: MethodDescriptor? = null,
    val finBigCardFaceViewClass: ClassDescriptor? = null,
    val finBigCardSetUrlMethod: MethodDescriptor? = null,
    val cardDetailRspClass: ClassDescriptor? = null,
    val cardDetailGetCountThemesMethod: MethodDescriptor? = null,
    val cardDetailGetCardImgMethod: MethodDescriptor? = null,
    val cardDetailGetCardNameMethod: MethodDescriptor? = null,
    val cardDetailGetAidMethod: MethodDescriptor? = null,
    val routerBuilderClass: ClassDescriptor? = null,
    val routerBuilderVMethod: MethodDescriptor? = null,
    val routerBuilderLMethod: MethodDescriptor? = null,
    val entranceSceneViewModelClass: ClassDescriptor? = null,
    val buildThemeItemListMethod: MethodDescriptor? = null,
    val buildThemeNameItemMethod: MethodDescriptor? = null,
    val uploadEntranceInfoMethod: MethodDescriptor? = null,
    val entranceThemeInfoField: FieldDescriptor? = null,
    val themeLiveDataField: FieldDescriptor? = null,
    val cardThemeClass: ClassDescriptor? = null,
    val cardThemeConstructor: ConstructorDescriptor? = null,
    val cardThemeSetCardImgMethod: MethodDescriptor? = null,
    val cardThemeSetCardThumbMethod: MethodDescriptor? = null,
    val cardThemeSetNameMethod: MethodDescriptor? = null,
    val cardThemeSetCardThemeIdMethod: MethodDescriptor? = null,
    val cardThemeSetSelectedMethod: MethodDescriptor? = null,
    val listUsageScenarioRspClass: ClassDescriptor? = null,
    val getScenarioMethod: MethodDescriptor? = null,
    val getDefaultCardThemeListMethod: MethodDescriptor? = null,
    val nfcDbHelperClass: ClassDescriptor? = null,
    val queryNfcCardMethod: MethodDescriptor? = null,
    val insertOrUpdateNfcCardMethod: MethodDescriptor? = null,
    val nfcCardDetailClass: ClassDescriptor? = null,
    val getOfficalUrlMethod: MethodDescriptor? = null,
    val setCardImgUrlMethod: MethodDescriptor? = null,
    val setCardImgMethod: MethodDescriptor? = null,
    val setCardNameMethod: MethodDescriptor? = null,
    val getCardNameMethod: MethodDescriptor? = null,
    val busDetailActivityClass: ClassDescriptor? = null,
    val entranceSceneThemeActivityClass: ClassDescriptor? = null,
    val cardThemeActivityClass: ClassDescriptor? = null,
    val cardThemeD4Method: MethodDescriptor? = null,
    val cardThemeF4Method: MethodDescriptor? = null,
    val cardThemeSelectedField: FieldDescriptor? = null,
    val cardThemeGetCardImgMethod: MethodDescriptor? = null,
    val cardThemePresentHClass: ClassDescriptor? = null,
    val cardThemeHMethodA: MethodDescriptor? = null,
    val editCardNameActivityClass: ClassDescriptor? = null,
    val editCardNameO3Method: MethodDescriptor? = null,
    val editCardNameR3Method: MethodDescriptor? = null,
    val doorDetailFragmentClass: ClassDescriptor? = null,
    val doorDetailS0Method: MethodDescriptor? = null,
    val doorDetailO1Method: MethodDescriptor? = null,
    val doorDetailFieldA: FieldDescriptor? = null,
    val busCardThemeChooseActivityClass: ClassDescriptor? = null,
    val busCardThemeCMethod: MethodDescriptor? = null,
    val busCardThemeInitViewMethod: MethodDescriptor? = null,
    val cropViewUtilsClass: ClassDescriptor? = null,
    val cropCompressMethod: MethodDescriptor? = null,
    val doorCardPageClass: ClassDescriptor? = null,
    val doorCardPageIsInterceptMethod: MethodDescriptor? = null,
    val busSeriesCardAdapterClass: ClassDescriptor? = null,
    val nfcCardClass: ClassDescriptor? = null,
    val nfcCardGetCardImgMethod: MethodDescriptor? = null,
    val nfcCardGetAidMethod: MethodDescriptor? = null,
    val doorDetailStringFieldCandidates: Map<String, Int> = emptyMap(),
    val scanErrors: List<String> = emptyList()
) {
    val isFaceViewResolved: Boolean
        get() = finUINfcCardFaceViewClass != null && setTitleVisibilityMethod != null && setLogoVisibilityMethod != null

    val isBigCardViewResolved: Boolean
        get() = finBigCardFaceViewClass != null && finBigCardSetUrlMethod != null

    val isThemeViewModelResolved: Boolean
        get() = entranceSceneViewModelClass != null && cardThemeClass != null

    val isCardDetailRspResolved: Boolean
        get() = cardDetailRspClass != null && cardDetailGetCountThemesMethod != null

    val isRouterBuilderResolved: Boolean
        get() = routerBuilderClass != null && routerBuilderVMethod != null

    val isCardThemeActivityResolved: Boolean
        get() = cardThemeActivityClass != null && cardThemeD4Method != null && cardThemeF4Method != null

    val isEditCardNameActivityResolved: Boolean
        get() = editCardNameActivityClass != null && editCardNameO3Method != null && editCardNameR3Method != null

    /** Transit card face data layer: requires all NfcCardDetail cover read/write methods. */
    val isCardDataResolved: Boolean
        get() = nfcCardDetailClass != null && cardDetailGetCardImgMethod != null && setCardImgMethod != null

    /** External scene (card list / scene thumbnails) coverage: adapter and data layer both resolved. */
    val isExternalSceneCovered: Boolean
        get() = isCardDataResolved && busSeriesCardAdapterClass != null

    /** NfcCard read-side redirect: the only effective path for overview card list faces. */
    val isNfcCardResolved: Boolean
        get() = nfcCardClass != null && nfcCardGetCardImgMethod != null && nfcCardGetAidMethod != null

    /** Access card detail field probe: installs only with a non-empty candidate pool. */
    val isDoorFieldProbeAvailable: Boolean
        get() = doorDetailFragmentClass != null && doorDetailStringFieldCandidates.isNotEmpty()

    val isFullyResolved: Boolean
        get() = isThemeViewModelResolved && isRouterBuilderResolved

    fun toCachePayload(fingerprint: String): AntiTearingCache.CachePayload {
        val map = buildMap<String, SymbolDescriptor> {
            finUINfcCardFaceViewClass?.let { put("finUINfcCardFaceViewClass", ClassSymbol(it)) }
            setTitleVisibilityMethod?.let { put("setTitleVisibilityMethod", MethodSymbol(it)) }
            setLogoVisibilityMethod?.let { put("setLogoVisibilityMethod", MethodSymbol(it)) }
            setCardIconAndNameMethod?.let { put("setCardIconAndNameMethod", MethodSymbol(it)) }
            showCardImgMethod?.let { put("showCardImgMethod", MethodSymbol(it)) }
            finBigCardFaceViewClass?.let { put("finBigCardFaceViewClass", ClassSymbol(it)) }
            finBigCardSetUrlMethod?.let { put("finBigCardSetUrlMethod", MethodSymbol(it)) }
            cardDetailRspClass?.let { put("cardDetailRspClass", ClassSymbol(it)) }
            cardDetailGetCountThemesMethod?.let { put("cardDetailGetCountThemesMethod", MethodSymbol(it)) }
            cardDetailGetCardImgMethod?.let { put("cardDetailGetCardImgMethod", MethodSymbol(it)) }
            cardDetailGetCardNameMethod?.let { put("cardDetailGetCardNameMethod", MethodSymbol(it)) }
            cardDetailGetAidMethod?.let { put("cardDetailGetAidMethod", MethodSymbol(it)) }
            routerBuilderClass?.let { put("routerBuilderClass", ClassSymbol(it)) }
            routerBuilderVMethod?.let { put("routerBuilderVMethod", MethodSymbol(it)) }
            routerBuilderLMethod?.let { put("routerBuilderLMethod", MethodSymbol(it)) }
            entranceSceneViewModelClass?.let { put("entranceSceneViewModelClass", ClassSymbol(it)) }
            buildThemeItemListMethod?.let { put("buildThemeItemListMethod", MethodSymbol(it)) }
            buildThemeNameItemMethod?.let { put("buildThemeNameItemMethod", MethodSymbol(it)) }
            uploadEntranceInfoMethod?.let { put("uploadEntranceInfoMethod", MethodSymbol(it)) }
            entranceThemeInfoField?.let { put("entranceThemeInfoField", FieldSymbol(it)) }
            themeLiveDataField?.let { put("themeLiveDataField", FieldSymbol(it)) }
            cardThemeClass?.let { put("cardThemeClass", ClassSymbol(it)) }
            cardThemeConstructor?.let { put("cardThemeConstructor", ConstructorSymbol(it)) }
            cardThemeSetCardImgMethod?.let { put("cardThemeSetCardImgMethod", MethodSymbol(it)) }
            cardThemeSetCardThumbMethod?.let { put("cardThemeSetCardThumbMethod", MethodSymbol(it)) }
            cardThemeSetNameMethod?.let { put("cardThemeSetNameMethod", MethodSymbol(it)) }
            cardThemeSetCardThemeIdMethod?.let { put("cardThemeSetCardThemeIdMethod", MethodSymbol(it)) }
            cardThemeSetSelectedMethod?.let { put("cardThemeSetSelectedMethod", MethodSymbol(it)) }
            listUsageScenarioRspClass?.let { put("listUsageScenarioRspClass", ClassSymbol(it)) }
            getScenarioMethod?.let { put("getScenarioMethod", MethodSymbol(it)) }
            getDefaultCardThemeListMethod?.let { put("getDefaultCardThemeListMethod", MethodSymbol(it)) }
            nfcDbHelperClass?.let { put("nfcDbHelperClass", ClassSymbol(it)) }
            queryNfcCardMethod?.let { put("queryNfcCardMethod", MethodSymbol(it)) }
            insertOrUpdateNfcCardMethod?.let { put("insertOrUpdateNfcCardMethod", MethodSymbol(it)) }
            nfcCardDetailClass?.let { put("nfcCardDetailClass", ClassSymbol(it)) }
            getOfficalUrlMethod?.let { put("getOfficalUrlMethod", MethodSymbol(it)) }
            setCardImgUrlMethod?.let { put("setCardImgUrlMethod", MethodSymbol(it)) }
            setCardImgMethod?.let { put("setCardImgMethod", MethodSymbol(it)) }
            setCardNameMethod?.let { put("setCardNameMethod", MethodSymbol(it)) }
            getCardNameMethod?.let { put("getCardNameMethod", MethodSymbol(it)) }
            busDetailActivityClass?.let { put("busDetailActivityClass", ClassSymbol(it)) }
            entranceSceneThemeActivityClass?.let { put("entranceSceneThemeActivityClass", ClassSymbol(it)) }
            cardThemeActivityClass?.let { put("cardThemeActivityClass", ClassSymbol(it)) }
            cardThemeD4Method?.let { put("cardThemeD4Method", MethodSymbol(it)) }
            cardThemeF4Method?.let { put("cardThemeF4Method", MethodSymbol(it)) }
            cardThemeSelectedField?.let { put("cardThemeSelectedField", FieldSymbol(it)) }
            cardThemeGetCardImgMethod?.let { put("cardThemeGetCardImgMethod", MethodSymbol(it)) }
            cardThemePresentHClass?.let { put("cardThemePresentHClass", ClassSymbol(it)) }
            cardThemeHMethodA?.let { put("cardThemeHMethodA", MethodSymbol(it)) }
            editCardNameActivityClass?.let { put("editCardNameActivityClass", ClassSymbol(it)) }
            editCardNameO3Method?.let { put("editCardNameO3Method", MethodSymbol(it)) }
            editCardNameR3Method?.let { put("editCardNameR3Method", MethodSymbol(it)) }
            doorDetailFragmentClass?.let { put("doorDetailFragmentClass", ClassSymbol(it)) }
            doorDetailS0Method?.let { put("doorDetailS0Method", MethodSymbol(it)) }
            doorDetailO1Method?.let { put("doorDetailO1Method", MethodSymbol(it)) }
            doorDetailFieldA?.let { put("doorDetailFieldA", FieldSymbol(it)) }
            busCardThemeChooseActivityClass?.let { put("busCardThemeChooseActivityClass", ClassSymbol(it)) }
            busCardThemeCMethod?.let { put("busCardThemeCMethod", MethodSymbol(it)) }
            busCardThemeInitViewMethod?.let { put("busCardThemeInitViewMethod", MethodSymbol(it)) }
            cropViewUtilsClass?.let { put("cropViewUtilsClass", ClassSymbol(it)) }
            cropCompressMethod?.let { put("cropCompressMethod", MethodSymbol(it)) }
            doorCardPageClass?.let { put("doorCardPageClass", ClassSymbol(it)) }
            doorCardPageIsInterceptMethod?.let { put("doorCardPageIsInterceptMethod", MethodSymbol(it)) }
            busSeriesCardAdapterClass?.let { put("busSeriesCardAdapterClass", ClassSymbol(it)) }
            nfcCardClass?.let { put("nfcCardClass", ClassSymbol(it)) }
            nfcCardGetCardImgMethod?.let { put("nfcCardGetCardImgMethod", MethodSymbol(it)) }
            nfcCardGetAidMethod?.let { put("nfcCardGetAidMethod", MethodSymbol(it)) }
            if (doorDetailStringFieldCandidates.isNotEmpty()) {
                put(KEY_DOOR_CANDIDATES, JsonSymbol(JSONObject(doorDetailStringFieldCandidates).toString()))
            }
            if (scanErrors.isNotEmpty()) {
                put(KEY_SCAN_ERRORS, JsonSymbol(JSONArray(scanErrors).toString()))
            }
        }
        return AntiTearingCache.CachePayload(fingerprint, ruleVersion, map)
    }

    companion object {
        const val KEY_DOOR_CANDIDATES = "doorDetailStringFieldCandidates"
        const val KEY_SCAN_ERRORS = "scanErrors"

        fun fromCachePayload(payload: AntiTearingCache.CachePayload): WalletSymbols {
            val symbols = payload.symbols
            val finUINfcCardFaceViewClass = (symbols["finUINfcCardFaceViewClass"] as? ClassSymbol)?.descriptor
            val setTitleVisibilityMethod = (symbols["setTitleVisibilityMethod"] as? MethodSymbol)?.descriptor
            val setLogoVisibilityMethod = (symbols["setLogoVisibilityMethod"] as? MethodSymbol)?.descriptor
            val setCardIconAndNameMethod = (symbols["setCardIconAndNameMethod"] as? MethodSymbol)?.descriptor
            val showCardImgMethod = (symbols["showCardImgMethod"] as? MethodSymbol)?.descriptor
            val finBigCardFaceViewClass = (symbols["finBigCardFaceViewClass"] as? ClassSymbol)?.descriptor
            val finBigCardSetUrlMethod = (symbols["finBigCardSetUrlMethod"] as? MethodSymbol)?.descriptor
            val cardDetailRspClass = (symbols["cardDetailRspClass"] as? ClassSymbol)?.descriptor
            val cardDetailGetCountThemesMethod = (symbols["cardDetailGetCountThemesMethod"] as? MethodSymbol)?.descriptor
            val cardDetailGetCardImgMethod = (symbols["cardDetailGetCardImgMethod"] as? MethodSymbol)?.descriptor
            val cardDetailGetCardNameMethod = (symbols["cardDetailGetCardNameMethod"] as? MethodSymbol)?.descriptor
            val cardDetailGetAidMethod = (symbols["cardDetailGetAidMethod"] as? MethodSymbol)?.descriptor
            val routerBuilderClass = (symbols["routerBuilderClass"] as? ClassSymbol)?.descriptor
            val routerBuilderVMethod = (symbols["routerBuilderVMethod"] as? MethodSymbol)?.descriptor
            val routerBuilderLMethod = (symbols["routerBuilderLMethod"] as? MethodSymbol)?.descriptor
            val entranceSceneViewModelClass = (symbols["entranceSceneViewModelClass"] as? ClassSymbol)?.descriptor
            val buildThemeItemListMethod = (symbols["buildThemeItemListMethod"] as? MethodSymbol)?.descriptor
            val buildThemeNameItemMethod = (symbols["buildThemeNameItemMethod"] as? MethodSymbol)?.descriptor
            val uploadEntranceInfoMethod = (symbols["uploadEntranceInfoMethod"] as? MethodSymbol)?.descriptor
            val entranceThemeInfoField = (symbols["entranceThemeInfoField"] as? FieldSymbol)?.descriptor
            val themeLiveDataField = (symbols["themeLiveDataField"] as? FieldSymbol)?.descriptor
            val cardThemeClass = (symbols["cardThemeClass"] as? ClassSymbol)?.descriptor
            val cardThemeConstructor = (symbols["cardThemeConstructor"] as? ConstructorSymbol)?.descriptor
            val cardThemeSetCardImgMethod = (symbols["cardThemeSetCardImgMethod"] as? MethodSymbol)?.descriptor
            val cardThemeSetCardThumbMethod = (symbols["cardThemeSetCardThumbMethod"] as? MethodSymbol)?.descriptor
            val cardThemeSetNameMethod = (symbols["cardThemeSetNameMethod"] as? MethodSymbol)?.descriptor
            val cardThemeSetCardThemeIdMethod = (symbols["cardThemeSetCardThemeIdMethod"] as? MethodSymbol)?.descriptor
            val cardThemeSetSelectedMethod = (symbols["cardThemeSetSelectedMethod"] as? MethodSymbol)?.descriptor
            val listUsageScenarioRspClass = (symbols["listUsageScenarioRspClass"] as? ClassSymbol)?.descriptor
            val getScenarioMethod = (symbols["getScenarioMethod"] as? MethodSymbol)?.descriptor
            val getDefaultCardThemeListMethod = (symbols["getDefaultCardThemeListMethod"] as? MethodSymbol)?.descriptor
            val nfcDbHelperClass = (symbols["nfcDbHelperClass"] as? ClassSymbol)?.descriptor
            val queryNfcCardMethod = (symbols["queryNfcCardMethod"] as? MethodSymbol)?.descriptor
            val insertOrUpdateNfcCardMethod = (symbols["insertOrUpdateNfcCardMethod"] as? MethodSymbol)?.descriptor
            val nfcCardDetailClass = (symbols["nfcCardDetailClass"] as? ClassSymbol)?.descriptor
            val getOfficalUrlMethod = (symbols["getOfficalUrlMethod"] as? MethodSymbol)?.descriptor
            val setCardImgUrlMethod = (symbols["setCardImgUrlMethod"] as? MethodSymbol)?.descriptor
            val setCardImgMethod = (symbols["setCardImgMethod"] as? MethodSymbol)?.descriptor
            val setCardNameMethod = (symbols["setCardNameMethod"] as? MethodSymbol)?.descriptor
            val getCardNameMethod = (symbols["getCardNameMethod"] as? MethodSymbol)?.descriptor
            val busDetailActivityClass = (symbols["busDetailActivityClass"] as? ClassSymbol)?.descriptor
            val entranceSceneThemeActivityClass = (symbols["entranceSceneThemeActivityClass"] as? ClassSymbol)?.descriptor
            val cardThemeActivityClass = (symbols["cardThemeActivityClass"] as? ClassSymbol)?.descriptor
            val cardThemeD4Method = (symbols["cardThemeD4Method"] as? MethodSymbol)?.descriptor
            val cardThemeF4Method = (symbols["cardThemeF4Method"] as? MethodSymbol)?.descriptor
            val cardThemeSelectedField = (symbols["cardThemeSelectedField"] as? FieldSymbol)?.descriptor
            val cardThemeGetCardImgMethod = (symbols["cardThemeGetCardImgMethod"] as? MethodSymbol)?.descriptor
            val cardThemePresentHClass = (symbols["cardThemePresentHClass"] as? ClassSymbol)?.descriptor
            val cardThemeHMethodA = (symbols["cardThemeHMethodA"] as? MethodSymbol)?.descriptor
            val editCardNameActivityClass = (symbols["editCardNameActivityClass"] as? ClassSymbol)?.descriptor
            val editCardNameO3Method = (symbols["editCardNameO3Method"] as? MethodSymbol)?.descriptor
            val editCardNameR3Method = (symbols["editCardNameR3Method"] as? MethodSymbol)?.descriptor
            val doorDetailFragmentClass = (symbols["doorDetailFragmentClass"] as? ClassSymbol)?.descriptor
            val doorDetailS0Method = (symbols["doorDetailS0Method"] as? MethodSymbol)?.descriptor
            val doorDetailO1Method = (symbols["doorDetailO1Method"] as? MethodSymbol)?.descriptor
            val doorDetailFieldA = (symbols["doorDetailFieldA"] as? FieldSymbol)?.descriptor
            val busCardThemeChooseActivityClass = (symbols["busCardThemeChooseActivityClass"] as? ClassSymbol)?.descriptor
            val busCardThemeCMethod = (symbols["busCardThemeCMethod"] as? MethodSymbol)?.descriptor
            val busCardThemeInitViewMethod = (symbols["busCardThemeInitViewMethod"] as? MethodSymbol)?.descriptor
            val cropViewUtilsClass = (symbols["cropViewUtilsClass"] as? ClassSymbol)?.descriptor
            val cropCompressMethod = (symbols["cropCompressMethod"] as? MethodSymbol)?.descriptor
            val doorCardPageClass = (symbols["doorCardPageClass"] as? ClassSymbol)?.descriptor
            val doorCardPageIsInterceptMethod = (symbols["doorCardPageIsInterceptMethod"] as? MethodSymbol)?.descriptor
            val busSeriesCardAdapterClass = (symbols["busSeriesCardAdapterClass"] as? ClassSymbol)?.descriptor
            val nfcCardClass = (symbols["nfcCardClass"] as? ClassSymbol)?.descriptor
            val nfcCardGetCardImgMethod = (symbols["nfcCardGetCardImgMethod"] as? MethodSymbol)?.descriptor
            val nfcCardGetAidMethod = (symbols["nfcCardGetAidMethod"] as? MethodSymbol)?.descriptor
            val candidates = (symbols[KEY_DOOR_CANDIDATES] as? JsonSymbol)?.let { holder ->
                runCatching {
                    val obj = JSONObject(holder.raw)
                    buildMap {
                        for (key in obj.keys()) put(key, obj.optInt(key))
                    }
                }.getOrDefault(emptyMap())
            } ?: emptyMap()
            val errors = (symbols[KEY_SCAN_ERRORS] as? JsonSymbol)?.let { holder ->
                runCatching {
                    val array = JSONArray(holder.raw)
                    List(array.length()) { array.optString(it) }
                }.getOrDefault(emptyList())
            } ?: emptyList()
            return WalletSymbols(
                ruleVersion = payload.ruleVersion,
                hostFingerprint = payload.fingerprint,
                finUINfcCardFaceViewClass = finUINfcCardFaceViewClass,
            setTitleVisibilityMethod = setTitleVisibilityMethod,
            setLogoVisibilityMethod = setLogoVisibilityMethod,
            setCardIconAndNameMethod = setCardIconAndNameMethod,
            showCardImgMethod = showCardImgMethod,
            finBigCardFaceViewClass = finBigCardFaceViewClass,
            finBigCardSetUrlMethod = finBigCardSetUrlMethod,
            cardDetailRspClass = cardDetailRspClass,
            cardDetailGetCountThemesMethod = cardDetailGetCountThemesMethod,
            cardDetailGetCardImgMethod = cardDetailGetCardImgMethod,
            cardDetailGetCardNameMethod = cardDetailGetCardNameMethod,
            cardDetailGetAidMethod = cardDetailGetAidMethod,
            routerBuilderClass = routerBuilderClass,
            routerBuilderVMethod = routerBuilderVMethod,
            routerBuilderLMethod = routerBuilderLMethod,
            entranceSceneViewModelClass = entranceSceneViewModelClass,
            buildThemeItemListMethod = buildThemeItemListMethod,
            buildThemeNameItemMethod = buildThemeNameItemMethod,
            uploadEntranceInfoMethod = uploadEntranceInfoMethod,
            entranceThemeInfoField = entranceThemeInfoField,
            themeLiveDataField = themeLiveDataField,
            cardThemeClass = cardThemeClass,
            cardThemeConstructor = cardThemeConstructor,
            cardThemeSetCardImgMethod = cardThemeSetCardImgMethod,
            cardThemeSetCardThumbMethod = cardThemeSetCardThumbMethod,
            cardThemeSetNameMethod = cardThemeSetNameMethod,
            cardThemeSetCardThemeIdMethod = cardThemeSetCardThemeIdMethod,
            cardThemeSetSelectedMethod = cardThemeSetSelectedMethod,
            listUsageScenarioRspClass = listUsageScenarioRspClass,
            getScenarioMethod = getScenarioMethod,
            getDefaultCardThemeListMethod = getDefaultCardThemeListMethod,
            nfcDbHelperClass = nfcDbHelperClass,
            queryNfcCardMethod = queryNfcCardMethod,
            insertOrUpdateNfcCardMethod = insertOrUpdateNfcCardMethod,
            nfcCardDetailClass = nfcCardDetailClass,
            getOfficalUrlMethod = getOfficalUrlMethod,
            setCardImgUrlMethod = setCardImgUrlMethod,
            setCardImgMethod = setCardImgMethod,
            setCardNameMethod = setCardNameMethod,
            getCardNameMethod = getCardNameMethod,
            busDetailActivityClass = busDetailActivityClass,
            entranceSceneThemeActivityClass = entranceSceneThemeActivityClass,
            cardThemeActivityClass = cardThemeActivityClass,
            cardThemeD4Method = cardThemeD4Method,
            cardThemeF4Method = cardThemeF4Method,
            cardThemeSelectedField = cardThemeSelectedField,
            cardThemeGetCardImgMethod = cardThemeGetCardImgMethod,
            cardThemePresentHClass = cardThemePresentHClass,
            cardThemeHMethodA = cardThemeHMethodA,
            editCardNameActivityClass = editCardNameActivityClass,
            editCardNameO3Method = editCardNameO3Method,
            editCardNameR3Method = editCardNameR3Method,
            doorDetailFragmentClass = doorDetailFragmentClass,
            doorDetailS0Method = doorDetailS0Method,
            doorDetailO1Method = doorDetailO1Method,
            doorDetailFieldA = doorDetailFieldA,
            busCardThemeChooseActivityClass = busCardThemeChooseActivityClass,
            busCardThemeCMethod = busCardThemeCMethod,
            busCardThemeInitViewMethod = busCardThemeInitViewMethod,
            cropViewUtilsClass = cropViewUtilsClass,
            cropCompressMethod = cropCompressMethod,
            doorCardPageClass = doorCardPageClass,
            doorCardPageIsInterceptMethod = doorCardPageIsInterceptMethod,
            busSeriesCardAdapterClass = busSeriesCardAdapterClass,
            nfcCardClass = nfcCardClass,
            nfcCardGetCardImgMethod = nfcCardGetCardImgMethod,
            nfcCardGetAidMethod = nfcCardGetAidMethod,
                doorDetailStringFieldCandidates = candidates,
                scanErrors = errors
            )
        }
    }
}
