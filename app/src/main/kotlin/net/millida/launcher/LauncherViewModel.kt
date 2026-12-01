package net.millida.launcher

import android.app.Application
import android.util.Log
import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.millida.launcher.core.LowMemoryNotice
import net.millida.launcher.core.MemoryTuning
import net.millida.launcher.core.account.Account
import net.millida.launcher.core.account.AccountKind
import net.millida.launcher.core.account.DevicePoll
import net.millida.launcher.core.account.FirstRunGameStep
import net.millida.launcher.core.account.LoginGate
import net.millida.launcher.core.account.LoginWaitWatch
import net.millida.launcher.core.account.GameSession
import net.millida.launcher.core.account.MicrosoftSignInRequired
import net.millida.launcher.core.account.OfflineAuth
import net.millida.launcher.core.account.PendingLogin
import net.millida.launcher.core.account.RateLimited
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.catalog.CatalogItem
import net.millida.launcher.core.catalog.CatalogSource
import net.millida.launcher.core.catalog.CatalogVersion
import net.millida.launcher.core.catalog.ContentKind
import net.millida.launcher.core.catalog.MillidaItem
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.i18n.trKey
import net.millida.launcher.core.links.MillidaLink
import net.millida.launcher.core.links.MillidaLinks
import net.millida.launcher.core.remoteui.RemoteUiBridgeRules
import net.millida.launcher.core.game.WorldCard
import net.millida.launcher.core.profile.ContentFile
import net.millida.launcher.core.install.InstallStage
import net.millida.launcher.core.install.LoaderFilesMissing
import net.millida.launcher.core.loader.ForgeFamilyInstaller
import net.millida.launcher.core.loader.ForgeInstallStep
import net.millida.launcher.core.loader.LoaderKind
import net.millida.launcher.core.mojang.MojangJson
import net.millida.launcher.core.mojang.VersionManifest
import net.millida.launcher.core.hosting.HostingServerState
import net.millida.launcher.core.cabinet.AchievementsPage
import net.millida.launcher.core.cabinet.NewsItem
import net.millida.launcher.core.cabinet.WalletBalance
import net.millida.launcher.core.cabinet.WalletOperation
import net.millida.launcher.core.content.BisectNext
import net.millida.launcher.core.content.BisectState
import net.millida.launcher.core.content.MissingMod
import net.millida.launcher.core.content.ModBisect
import net.millida.launcher.core.content.ModCompat
import net.millida.launcher.core.content.PreLaunchCache
import net.millida.launcher.core.content.ModDependencies
import net.millida.launcher.core.content.PhoneBlockedMods
import net.millida.launcher.core.content.newestInstallable
import net.millida.launcher.core.content.SafetyReport
import net.millida.launcher.core.content.ShaderKit
import net.millida.launcher.core.profile.BuildFileEntry
import net.millida.launcher.core.content.UpdatePlan
import net.millida.launcher.core.cosmetics.CosmeticsModState
import net.millida.launcher.core.cosmetics.LaunchModAction
import net.millida.launcher.core.cosmetics.MillidaModOffer
import net.millida.launcher.core.cosmetics.SkinDiagnosis
import net.millida.launcher.core.friends.ChatTarget
import net.millida.launcher.core.friends.Dialog
import net.millida.launcher.core.friends.Friend
import net.millida.launcher.core.friends.FriendsErrors
import net.millida.launcher.core.friends.FriendRequests
import net.millida.launcher.core.game.WorldBackup
import net.millida.launcher.core.hosting.HostingDetails
import net.millida.launcher.core.hosting.HostingEvent
import net.millida.launcher.core.hosting.HostingStats
import net.millida.launcher.core.media.Screenshot
import net.millida.launcher.core.packs.MyPack
import net.millida.launcher.core.packs.PackAccessDenied
import net.millida.launcher.core.packs.PackAccessLost
import net.millida.launcher.core.packs.PackAccessWatch
import net.millida.launcher.core.packs.PackAdmission
import net.millida.launcher.core.packs.PackLaunchGate
import net.millida.launcher.core.packs.PackLaunches
import net.millida.launcher.core.packs.PackNames
import net.millida.launcher.core.packs.PackOriginStore
import net.millida.launcher.core.packs.PackProgress
import net.millida.launcher.core.packs.SharedPackView
import net.millida.launcher.core.profile.BuildMeta
import net.millida.launcher.core.profile.MigratePlan
import net.millida.launcher.core.profile.PlayStats
import net.millida.launcher.core.servers.OwnServer
import net.millida.launcher.core.servers.OwnServers
import net.millida.launcher.core.servers.ServerEntry
import net.millida.launcher.core.servers.ServerStatus
import net.millida.launcher.core.skins.TextureEntry
import net.millida.launcher.core.skins.TextureKind
import net.millida.launcher.core.sync.CloudStatus
import net.millida.launcher.core.sync.PullReport
import net.millida.launcher.core.update.ReleaseNotes
import net.millida.launcher.core.update.ReleaseNotesParser
import net.millida.launcher.core.update.WhatsNewGate
import net.millida.launcher.core.update.InstallMoment
import net.millida.launcher.core.update.UpdateFaults
import net.millida.launcher.core.update.UpdatePolicy
import net.millida.launcher.core.update.UpdateRelease
import net.millida.launcher.core.update.UpdateVerdict
import net.millida.launcher.core.bedrock.BEDROCK_PROXY_HOST
import net.millida.launcher.core.bedrock.BEDROCK_PROXY_PORT
import net.millida.launcher.core.bedrock.BedrockBridge
import net.millida.launcher.core.bedrock.VIAPROXY_SIZE
import net.millida.launcher.core.bedrock.isBedrockAddress
import net.millida.launcher.core.bedrock.parseBedrockAddress
import net.millida.launcher.core.portal.AccountDetails
import net.millida.launcher.core.portal.AccountSession
import net.millida.launcher.core.portal.PortalProfile
import net.millida.launcher.core.portal.Privacy
import net.millida.launcher.core.profile.DISABLED_SUFFIX
import net.millida.launcher.core.profile.OldLogs
import net.millida.launcher.core.profile.Profile
import net.millida.launcher.core.rating.LicenseFilter
import net.millida.launcher.core.rating.RatedServer
import net.millida.launcher.core.rating.RatingSort
import net.millida.launcher.core.rating.ServerFilters
import net.millida.launcher.core.rating.VersionFacet
import net.millida.launcher.core.rating.newestFirst
import net.millida.launcher.core.telemetry.BeatState
import net.millida.launcher.core.telemetry.EventData
import net.millida.launcher.core.telemetry.LaunchFacts
import net.millida.launcher.core.telemetry.TelemetryCore
import net.millida.launcher.core.telemetry.TelemetryPrivacy
import net.millida.launcher.core.telemetry.TelemetryType
import net.millida.launcher.runtime.GameSession as RuntimeSession
import net.millida.launcher.ui.signInService
import net.millida.launcher.ui.catalog.CatalogHost
import net.millida.launcher.ui.catalog.CatalogModel
import net.millida.launcher.ui.catalog.CatalogTab
import net.millida.launcher.ui.catalog.MillidaShelfHost
import net.millida.launcher.ui.catalog.MillidaShelfModel
import net.millida.launcher.ui.catalog.AiBuilderModel
import net.millida.launcher.ui.catalog.MillidaContentHost
import net.millida.launcher.ui.catalog.MillidaContentModel
import net.millida.launcher.ui.build.PackUpdateModel
import net.millida.launcher.core.catalog.MillidaCatalog
import net.millida.launcher.core.hub.HubClient
import net.millida.launcher.core.hub.PhoneBlocked
import net.millida.launcher.core.media.LobbyMusic
import net.millida.launcher.core.media.LiveWallpaper
import net.millida.launcher.core.premium.PremiumClient
import net.millida.launcher.ui.character.art
import net.millida.launcher.ui.home.AmbientModel
import net.millida.launcher.ui.home.HubModel
import net.millida.launcher.ui.premium.PremiumModel
import net.millida.launcher.core.skins.CapeOffer
import net.millida.launcher.core.skins.GameProfile
import net.millida.launcher.core.skins.ImportedTexture
import net.millida.launcher.ui.character.LicenceModel
import net.millida.launcher.ui.character.MojangCapes
import net.millida.launcher.ui.character.slimArms
import net.millida.launcher.core.skins.Reward
import net.millida.launcher.core.skins.WardrobeItem
import net.millida.launcher.core.game.FrameCap
import net.millida.launcher.core.launch.JvmOptions
import net.millida.launcher.core.input.GamepadMap
import net.millida.launcher.core.http.CellularDownload
import net.millida.launcher.core.game.GameResolution
import net.millida.launcher.core.game.VideoSettings
import net.millida.launcher.core.hud.HudStore
import net.millida.launcher.core.hud.HudLayout
import net.millida.launcher.core.rubies.Festive
import net.millida.launcher.core.runtime.PhoneVersions
import net.millida.launcher.core.runtime.RendererCatalog
import net.millida.launcher.core.runtime.RuntimeImport
import net.millida.launcher.core.runtime.RuntimeManifest
import net.millida.launcher.core.support.ReportRedaction
import net.millida.launcher.ui.home.JoinPrompt
import net.millida.launcher.ui.home.LobbyModel
import net.millida.launcher.ui.humanSize
import net.millida.launcher.ui.isCustomAccent
import net.millida.launcher.ui.openLink
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Five places live in the bottom bar; everything else hangs off MORE. A phone
 * bar with more than five entries turns into a row of unreadable icons, so the
 * rare screens are reached from a list instead.
 */
enum class Screen {
    HOME, BUILD, SERVERS, CATALOG, ACCOUNT, MORE, SETTINGS, SKINS, HOSTING, HOSTING_MANAGE,
    BEDROCK, PACKS, FRIENDS, CHAT, CABINET, SCREENSHOTS, SHOP,
    PREMIUM, PLUS,
}

val rootTabs: List<Screen> = listOf(Screen.HOME, Screen.CATALOG, Screen.SKINS, Screen.SHOP, Screen.MORE)

val Screen.isRoot: Boolean get() = this in rootTabs

fun rootTabOf(screen: Screen): Screen = when (screen) {
    Screen.HOME, Screen.BUILD -> Screen.HOME
    Screen.CATALOG -> Screen.CATALOG
    Screen.SKINS -> Screen.SKINS
    Screen.SHOP -> Screen.SHOP
    Screen.MORE, Screen.ACCOUNT, Screen.SERVERS, Screen.FRIENDS, Screen.CHAT, Screen.HOSTING,
    Screen.HOSTING_MANAGE, Screen.CABINET, Screen.PACKS, Screen.SCREENSHOTS, Screen.BEDROCK,
    Screen.SETTINGS -> Screen.MORE
    Screen.PREMIUM, Screen.PLUS -> Screen.MORE
}

/** A part of the app that loads on its own, so its wait and its failure stay inside it. */
enum class Area { SERVERS, CATALOG, FRIENDS, CABINET, PACKS, HOSTING, HOSTED_SERVER, SKINS, BUILD, SHOP, ACCOUNT, SHOTS }

enum class BuildTab(private val labelKey: String) {
    CONTENT(trKey("Содержимое")),
    WORLDS(trKey("Миры")),
    SERVERS(trKey("Серверы")),
    SHOTS(trKey("Снимки")),
    LOGS(trKey("Журнал")),
    OPTIONS(trKey("Параметры")),;

    val label: String get() = tr(labelKey)
}

internal val MICROSOFT_LOGIN_TASK: String get() = tr("Вход через Microsoft")

internal val MILLIDA_LOGIN_TASK: String get() = tr("Вход через Millida")

data class LoginPrompt(
    val code: String,
    val url: String,
    val kind: AccountKind,
    val inline: Boolean = false,
)

enum class ToastTone { Success, Info, Error }

data class Message(
    val id: Long,
    val text: String,
    val isError: Boolean,
    val tone: ToastTone = if (isError) ToastTone.Error else ToastTone.Success,
)

/** A start held back until the player agrees to play on a phone with little memory. */
data class PendingLite(val profile: Profile, val serverAddress: String)

data class PendingPlay(val profile: Profile, val serverAddress: String, val notice: LowMemoryNotice)

data class PendingModOffer(val profile: Profile, val serverAddress: String)

/** A dependency the build lacks, with the catalogue version that fills the gap. */
data class InstallableMod(val missing: MissingMod, val version: CatalogVersion)

data class PendingMissingMods(val profile: Profile, val serverAddress: String, val mods: List<InstallableMod>)

/** Mods that would stop the game from starting, found before the start; the player decides whether to switch them off. */
data class PendingModProblems(val profile: Profile, val serverAddress: String, val problems: List<ModCompat.Problem>)

/** A start that has to download [bytes] while the phone is on a metered network. */
data class PendingCellular(val profile: Profile, val serverAddress: String, val bytes: Long)

/** A server's own pack, waiting for the player's word before a join (desktop serverPack.ts). */
data class ServerPackAsk(
    val address: String,
    val name: String,
    val pack: net.millida.launcher.core.hosting.ServerPackFile,
    /** The build already made from this pack, behind the server's version; null — not installed yet. */
    val outdated: Profile? = null,
    val serverId: String = "",
    val revision: String = "",
)

/** The crash-mod search of the opened build and what it asks next. */
data class BisectUi(val profileId: String, val state: net.millida.launcher.core.content.BisectState, val next: net.millida.launcher.core.content.BisectNext)

/** [file] is needed by [by]; switching it off asks first. */
data class ContentNeeded(val file: ContentFile, val by: List<String>)

data class UiState(
    val screen: Screen = Screen.HOME,
    val profiles: List<Profile> = emptyList(),
    val versions: List<VersionManifest.ManifestEntry> = emptyList(),
    val renderers: List<RuntimeManifest.RendererEntry> = emptyList(),
    /** Which game versions a phone is offered first; the runtime manifest can change it without a release. */
    val phoneVersions: PhoneVersions = PhoneVersions.DEFAULT,
    val safeGraphics: Boolean = true,
    /** Каталог и Хостинг показываются экранами сайта (WebView), если модуль проверен. */
    val remoteUi: Boolean = true,
    val testing: Boolean = false,
    /** Каталог открыт нативным экраном (его позвал экран сайта: установка, карточка проекта). */
    val nativeCatalog: Boolean = false,
    val memoryCeilingMb: Int = 4096,
    val accounts: List<Account> = emptyList(),
    val account: Account? = null,
    val portal: PortalProfile? = null,
    val privacy: Privacy? = null,
    val hosted: List<HostingServerState> = emptyList(),
    val tasks: List<String> = emptyList(),
    val progress: Float = 0f,
    val progressNote: String = "",
    val messages: List<Message> = emptyList(),
    val loginPrompt: LoginPrompt? = null,
    val loginRetryAtMs: Long = 0L,
    val details: AccountDetails? = null,
    val sessions: List<AccountSession> = emptyList(),
    val nicknameDraft: String = "",
    val linkUrl: String = "",
    val gameProfile: GameProfile? = null,
    val wardrobe: List<WardrobeItem> = emptyList(),
    val capes: List<CapeOffer> = emptyList(),
    val rewards: List<Reward> = emptyList(),
    val servers: List<RatedServer> = emptyList(),
    val serversTotal: Int = 0,
    val serverQuery: String = "",
    val serverSort: RatingSort = RatingSort.RATING,
    val serverLicense: LicenseFilter = LicenseFilter.ANY,
    val serverVersion: String = "",
    val serverCategory: String = "",
    val serverOnline: String = "",
    val serverVersions: List<VersionFacet> = emptyList(),
    val serversFor: String = "",
    val activeProfileId: String? = null,
    val openedProfileId: String? = null,
    val buildTab: BuildTab = BuildTab.CONTENT,
    val buildKind: ContentKind = ContentKind.MOD,
    val buildContent: List<ContentFile> = emptyList(),
    val buildWorlds: List<WorldCard> = emptyList(),
    val buildLog: String? = null,
    val deviceReport: String = "",
    val rendererId: String = "",
    val rendererAuto: Boolean = true,
    val resolutionPercent: Int = GameResolution.FULL,
    val highRefresh: Boolean = false,
    val lookSensitivity: Float = 1.0f,
    val memoryOverrideMb: Int = 0,
    val windowLayer: String = Prefs.LAYER_PACK,
    val importedRuntime: String? = null,
    val cosmetics: CosmeticsModState? = null,
    val skinDiagnosis: SkinDiagnosis? = null,
    val buildServers: List<ServerEntry> = emptyList(),
    val serverStatuses: Map<String, ServerStatus> = emptyMap(),
    val silentServers: Set<String> = emptySet(),
    val worldBackups: List<WorldBackup> = emptyList(),
    val shots: List<Screenshot> = emptyList(),
    val shotsScope: String? = null,
    val shotsTotal: Int = 0,
    val shotsAll: Int? = null,
    val buildMeta: BuildMeta? = null,
    val playStats: PlayStats? = null,
    val migratePlan: MigratePlan? = null,
    val contentUpdatePlan: UpdatePlan? = null,
    val safetyReport: SafetyReport? = null,
    val updateVerdict: UpdateVerdict? = null,
    val updateProgress: Float = 0f,
    val updateOffer: Boolean = false,
    val releaseNotes: ReleaseNotes? = null,
    val cloudStatus: CloudStatus? = null,
    val cloudReport: PullReport? = null,
    val myPacks: List<MyPack> = emptyList(),
    val packPreview: SharedPackView? = null,
    val hostingServerId: String = "",
    val hostingDetails: HostingDetails? = null,
    val hostingStats: HostingStats? = null,
    val hostingEvents: List<HostingEvent> = emptyList(),
    val friends: List<Friend> = emptyList(),
    val friendRequests: FriendRequests? = null,
    val dialogs: List<Dialog> = emptyList(),
    val chatTarget: ChatTarget? = null,
    val wallet: WalletBalance? = null,
    val walletHistory: List<WalletOperation> = emptyList(),
    val achievements: AchievementsPage? = null,
    val newsFeed: List<NewsItem> = emptyList(),
    val textureLibrary: List<TextureEntry> = emptyList(),
    val bundledRuntime: Boolean = false,
    val onboarding: Boolean = false,
    val wallpaperPath: String = "",
    val liveWallpaper: String = "",
    val wallpaperMotion: Boolean = LiveWallpaper.MOTION_DEFAULT,
    val cacheBytes: Long = 0,
    val duplicateBytes: Long = 0,
    val duplicateGroups: Int = 0,
    val themeMode: String = Prefs.THEME_DARK,
    val accentId: String = "green",
    val accentCustom: String = "",
    val preparingGame: Boolean = false,
    val bedrockMode: String = Prefs.BEDROCK_ASK,
    val bedrockOfficialReady: Boolean = false,
    val bedrockBridgeReady: Boolean = false,
    val bedrockBridgeProgress: Float = 0f,
    val bedrockTargetVersion: String = "",
    val appVersion: String = BuildConfig.VERSION_NAME,
    val loading: Set<Area> = emptySet(),
    val errors: Map<Area, String> = emptyMap(),
    val loadedAreas: Set<Area> = emptySet(),
    val millidaSignedIn: Boolean = false,
    val sessionExpired: AccountKind? = null,
    val gameStep: Boolean = false,
    val loginGate: Boolean = false,
    val guestAllowed: Boolean = false,
    val unreadMessages: Int = 0,
    val soundMode: String = Prefs.SOUND_NOTIFY,
    val soundVolume: Int = Prefs.SOUND_VOLUME_DEFAULT,
    val haptics: Boolean = true,
    val autoJump: Boolean = true,
    /** The active touch layout, read when the controls section opens; null until then. */
    val controls: HudLayout? = null,
    val profilesLoaded: Boolean = false,
    val lowMemoryNotice: LowMemoryNotice? = null,
    val lowMemoryPlay: PendingPlay? = null,
    /** «Для этого телефона мало памяти: включить лёгкий режим?» перед запуском большой сборки. */
    val liteOffer: PendingLite? = null,
    val liteMode: Boolean = false,
    val millidaModOffer: PendingModOffer? = null,
    val modProblems: PendingModProblems? = null,
    val cellularPlay: PendingCellular? = null,
    val linkJoin: MillidaLink.Join? = null,
    /** Swear words in other people's messages are masked (desktop chatSafety). */
    val chatFilter: Boolean = true,
    /** The New Year theme now (desktop festive.ts), by the service's clock. */
    val festive: net.millida.launcher.core.rubies.FestiveScene? = null,
    val festiveSnow: Boolean = true,
    val festiveMusic: Boolean = true,
    val serverPackAsk: ServerPackAsk? = null,
    val bisect: BisectUi? = null,
    val textScale: Int = 100,
    val highContrast: Boolean = false,
    val oldLogBytes: Long = 0,
    /** A mod other enabled mods need, waiting for «Выключить всё равно» (desktop 69307343). */
    val contentNeeded: ContentNeeded? = null,
    /** Servers a friend invited the player to (desktop FriendServers); empty hides the shelf. */
    val friendServers: List<net.millida.launcher.core.hosting.PlayedServer> = emptyList(),
) {
    val busy: String? get() = tasks.lastOrNull()

    val openedProfile: Profile? get() = profiles.firstOrNull { it.id == openedProfileId }

    val incomingRequests: Int get() = friendRequests?.incoming?.size ?: 0

    val friendsBadge: Int get() = unreadMessages + incomingRequests

    val serverFilterKey: String
        get() = listOf(serverQuery.trim(), serverSort.id, serverLicense.id.orEmpty(), serverVersion, serverCategory, serverOnline).joinToString("|")

    fun isLoading(area: Area): Boolean = area in loading

    fun errorOf(area: Area): String? = errors[area]
}

/** A server that did not answer drops its old status and is marked silent, so its row stops waiting. */
private fun UiState.withPings(asked: Collection<String>, answers: Map<String, ServerStatus>): UiState {
    val silent = asked.filterNot { it in answers }.toSet()
    return copy(
        serverStatuses = serverStatuses - silent + answers,
        silentServers = silentServers - answers.keys + silent,
    )
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val container = Container.get(application)
    private val prefs = Prefs(application)
    private val state = MutableStateFlow(
        UiState(
            chatFilter = prefs.chatFilter,
            textScale = prefs.textScale,
            highContrast = prefs.highContrast,
            festive = Festive.scene(null, prefs.festiveUntil, System.currentTimeMillis()),
            festiveSnow = prefs.festiveSnow,
            festiveMusic = prefs.festiveMusic,
        ),
    )
    val ui: StateFlow<UiState> = state.asStateFlow()

    val lobby = LobbyModel(container, viewModelScope) { text, isError -> notice(text, isError) }

    val support = SupportModel(application, container, prefs, viewModelScope) { text, isError -> notice(text, isError) }

    val shop = ShopModel(
        container = container,
        scope = viewModelScope,
        notice = { text, isError -> notice(text, isError) },
        onSessionLost = { viewModelScope.launch { millidaReady() } },
        onInventoryChanged = { if (state.value.gameProfile != null) loadSkins() },
    )

    private var loginJob: Job? = null
    private var openedLoginCode: String? = null
    private var playJob: Job? = null

    /** Dependencies already offered for a build in this session: one that did not help is not offered in a loop. */
    private val missingModsTried = HashMap<String, Set<String>>()
    private var packWatch: Job? = null
    private val packGate by lazy { PackLaunchGate(container.packApi) }
    private val memorySaveJobs = HashMap<String, Job>()
    private var messageSeq = 0L
    private val profileWrites = Mutex()
    private val microsoftRefreshLock = Mutex()
    private val areaTickets = ConcurrentHashMap<Area, Long>()
    private val ticketSeq = AtomicLong()
    private val friendsSeq = AtomicLong()
    private val bedrockSeq = AtomicLong()
    private val appResumed = MutableStateFlow(false)
    private val heldStart = MutableStateFlow(prefs.heldStart)
    private val gameReadyNotice = GameReadyNotice(application)
    private val joinNames = ConcurrentHashMap<String, String>()

    val catalogModel = CatalogModel(
        container,
        viewModelScope,
        object : CatalogHost {
            override val profiles: List<Profile> get() = state.value.profiles
            override val activeProfileId: String? get() = state.value.activeProfileId

            override fun notice(text: String, isError: Boolean) = this@LauncherViewModel.notice(text, isError)

            override fun errorText(error: Throwable): String = loadErrorText(error)

            override fun buildInstalled(profile: Profile) {
                reloadProfiles()
                if (state.value.screen == Screen.CATALOG) {
                    openBuild(profile)
                } else {
                    this@LauncherViewModel.notice(tr("Сборка «{name}» готова", profile.name))
                }
                if (!appResumed.value) gameReadyNotice.showBuild(profile.name)
            }

            override fun keepAlive(): Job = keepAliveWhilePreparing()

            override fun markPending() = this@LauncherViewModel.markPending(Area.CATALOG)

            override suspend fun loadArea(block: suspend (current: () -> Boolean) -> Unit) =
                this@LauncherViewModel.loadArea(Area.CATALOG) { ticket -> block { ticket.current } }
        },
    )

    val millidaShelf = MillidaShelfModel(
        container,
        viewModelScope,
        catalogModel,
        object : MillidaShelfHost {
            override val signedIn: Boolean get() = state.value.millidaSignedIn

            override fun notice(text: String, isError: Boolean) = this@LauncherViewModel.notice(text, isError)

            override fun errorText(error: Throwable): String = loadErrorText(error)

            override fun signIn() = loginMillida()

            override fun openExternal(url: String): Boolean = openLink(getApplication<Application>(), url)
        },
    )

    private val millidaHost = object : MillidaContentHost {
        override val signedIn: Boolean get() = state.value.millidaSignedIn
        override val profiles: List<Profile> get() = state.value.profiles
        override val activeProfileId: String? get() = state.value.activeProfileId

        override fun notice(text: String, isError: Boolean) = this@LauncherViewModel.notice(text, isError)

        override fun errorText(error: Throwable): String = loadErrorText(error)

        override fun signIn() = loginMillida()

        override fun openExternal(url: String): Boolean = openLink(getApplication<Application>(), url)
    }

    val millidaContent = MillidaContentModel(container, viewModelScope, catalogModel, millidaShelf, millidaHost)

    val aiBuilder = AiBuilderModel(container, viewModelScope, catalogModel, millidaHost)

    /** Milli, the chat pack builder; it installs through [aiBuilder]'s pass with the versions it picked. */
    private val wakeOnJoin = net.millida.launcher.core.hosting.WakeOnJoin(container.millidaAuth)

    /** The party (desktop state/party.ts), polled while the launcher is on screen. */
    val party = PartyModel(container.millidaAuth, viewModelScope) { text, isError -> notice(text, isError) }
    val elfLetter = net.millida.launcher.ui.shop.ElfLetterModel(container, viewModelScope) { text, isError -> notice(text, isError) }

    init {
        viewModelScope.launch {
            combine(appResumed, state.map { it.millidaSignedIn }) { resumed, signedIn -> resumed && signedIn }
                .distinctUntilChanged()
                .collectLatest { live ->
                    while (live) {
                        party.refresh()
                        delay(if (party.state.value.party != null || party.state.value.invites.isNotEmpty()) PARTY_BUSY_MS else PARTY_IDLE_MS)
                    }
                }
        }
    }

    val milli = net.millida.launcher.ui.milli.MilliModel(container, viewModelScope, aiBuilder, millidaHost, prefs)

    val packUpdates = PackUpdateModel(container, viewModelScope, catalogModel, millidaShelf, millidaHost)

    init {
        // Catalogue builds that update by themselves are brought up to date while the launcher is on screen.
        viewModelScope.launch {
            appResumed.collectLatest { resumed ->
                if (!resumed) return@collectLatest
                delay(net.millida.launcher.core.packs.PackAutoPass.FIRST_MS)
                while (true) {
                    if (state.value.millidaSignedIn) packUpdates.autoPass(state.value.profiles)
                    delay(net.millida.launcher.core.packs.PackAutoPass.EVERY_MS)
                }
            }
        }
    }

    val hub = HubModel(application, HubClient(container.millidaAuth), container.rating, viewModelScope, ::loadErrorText)

    val premium = PremiumModel(
        PremiumClient(container.millidaAuth, MillidaCatalog(container.millidaAuth)),
        HubClient(container.millidaAuth),
        viewModelScope,
        object : MillidaShelfHost {
            override val signedIn: Boolean get() = state.value.millidaSignedIn

            override fun notice(text: String, isError: Boolean) = this@LauncherViewModel.notice(text, isError)

            override fun errorText(error: Throwable): String = loadErrorText(error)

            override fun signIn() = loginMillida()

            override fun openExternal(url: String): Boolean = openLink(getApplication<Application>(), url)
        },
        installPack = { slug, title -> millidaShelf.openFromLink(MillidaLink.Install(MillidaShelfModel.SECTION, slug, name = title)) },
    )

    val ambient = AmbientModel(application, LobbyMusic(container.layout, container.downloader, container.resolver), viewModelScope)

    init {
        watchFestive()
    }

    val social = SocialModel(
        container,
        viewModelScope,
        object : SocialHost {
            override val ui: StateFlow<UiState> get() = state
            override val resumed: StateFlow<Boolean> get() = appResumed

            override fun updateUi(change: (UiState) -> UiState) = state.update(change)

            override fun notice(text: String, isError: Boolean) = this@LauncherViewModel.notice(text, isError)

            override fun reloadFriends() {
                loadFriends()
            }

            override fun recheckSignIn() {
                viewModelScope.launch { millidaReady() }
            }
        },
        FriendAlerts(application),
    )

    private val downloadNotice = DownloadNotice(application)

    /** Quick tasks never reach the shade; one that runs past the delay shows its progress there until it ends. */
    private fun watchDownloads() = viewModelScope.launch {
        state.map { it.busy != null }.distinctUntilChanged().collectLatest { busy ->
            if (!busy) {
                downloadNotice.clear()
                return@collectLatest
            }
            delay(DOWNLOAD_NOTICE_DELAY_MS)
            while (true) {
                val current = state.value
                val title = current.busy ?: break
                downloadNotice.show(title, current.progressNote, current.progress)
                delay(DOWNLOAD_NOTICE_STEP_MS)
            }
        }
    }

    /** The other half of [holdStart]: the start goes on by itself once the launcher is on screen again. */
    private fun watchHeldStart() = viewModelScope.launch {
        combine(appResumed, heldStart, state.map { it.profilesLoaded }) { resumed, held, loaded -> held.takeIf { resumed && loaded } }
            .distinctUntilChanged()
            .collect { held ->
                if (held == null) return@collect
                playJob?.join()
                if (!appResumed.value || heldStart.value != held) return@collect
                dropHeldStart()
                val profile = state.value.profiles.firstOrNull { it.id == held.profileId }
                if (profile == null || !held.due(System.currentTimeMillis())) return@collect
                play(
                    profile,
                    held.serverAddress,
                    memoryConfirmed = true,
                    modAnswered = true,
                    modsChecked = true,
                    networkChecked = true,
                )
            }
    }

    private fun holdStart(profile: Profile, serverAddress: String) {
        val held = HeldStart(profile.id, serverAddress, joinNames[serverAddress].orEmpty(), System.currentTimeMillis())
        prefs.heldStart = held
        heldStart.value = held
        gameReadyNotice.show(profile.name, held)
    }

    private fun dropHeldStart() {
        prefs.heldStart = null
        heldStart.value = null
        gameReadyNotice.clear()
    }

    init {
        watchDownloads()
        watchHeldStart()
        refreshPhoneBlocked()
        state.update {
            it.copy(
                rendererId = prefs.rendererId,
                rendererAuto = prefs.rendererId.isEmpty(),
                resolutionPercent = prefs.resolutionPercent,
                highRefresh = prefs.highRefresh,
                lookSensitivity = prefs.lookSensitivity,
                memoryOverrideMb = prefs.memoryOverrideMb,
                windowLayer = prefs.windowLayer,
                themeMode = prefs.themeMode,
                onboarding = !prefs.onboardingDone,
                lowMemoryNotice = if (prefs.lowMemoryNoticeHidden) null else MemoryTuning.lowMemory(container.deviceMemory()),
                bundledRuntime = container.bundledRuntime,
                wallpaperPath = prefs.wallpaperPath,
                liveWallpaper = prefs.liveWallpaper,
                wallpaperMotion = prefs.wallpaperMotion,
                accentId = prefs.accentId,
                accentCustom = prefs.accentCustom,
                bedrockMode = prefs.bedrockMode,
            safeGraphics = prefs.safeGraphics,
            liteMode = prefs.liteMode ?: MemoryTuning.liteByDefault(container.deviceMemory().totalMb),
            remoteUi = prefs.remoteUi,
            testing = prefs.testing,
                memoryCeilingMb = MemoryTuning.settingCeilingMb(container.deviceMemory().totalMb),
                soundMode = prefs.soundMode,
                soundVolume = prefs.soundVolume,
                haptics = prefs.haptics,
                autoJump = prefs.autoJump,
            )
        }
        if (prefs.soundMode != Prefs.SOUND_OFF) viewModelScope.launch { container.uiSoundPlayer.prepare() }
        // Both are quiet on purpose: a launcher that cannot reach the channel
        // still has to start.
        viewModelScope.launch { SelfInstallEvents.events.collect { notice(it.text, it.isError) } }
        checkUpdate()
        openWhatsNewIfDue()
        installBundledRuntime()
        viewModelScope.launch {
            val signedIn = millidaReady()
            runTask(tr("Читаем данные лаунчера"), silent = true) {
                val profiles = profileWrites.withLock {
                    try {
                        PackNames.migrate(container.profiles)
                    } catch (error: IOException) {
                        Log.w("millida", "названия сборок без версии сборки не записались: ${error.message}")
                        container.profiles.load()
                    }
                }
                val stored = container.accounts.migrate(prefs.activeAccountId, container.vault)
                if (stored.retired.isNotEmpty()) prefs.activeAccountId = stored.active
                val accounts = stored.accounts
                if (signedIn || accounts.any { it.kind == AccountKind.MILLIDA }) prefs.millidaEver = true
                val active = accounts.firstOrNull { it.id == stored.active }
                    ?: accounts.firstOrNull()
                val report = container.deviceReport()
                val remembered = prefs.activeProfileId.takeIf { id -> profiles.any { it.id == id } }
                state.update {
                    it.copy(
                        profiles = profiles,
                        accounts = accounts,
                        account = active,
                        activeProfileId = it.activeProfileId ?: remembered,
                        deviceReport = report,
                        importedRuntime = importedLabel(),
                        guestAllowed = LoginGate.guestAllowed(prefs.millidaEver),
                    )
                }
                val start = LoginGate.atStart(
                    active = active?.kind,
                    signedIn = signedIn,
                    firstRun = prefs.firstRun,
                    hasGame = accounts.any { FirstRunGameStep.isGameAccount(it.kind) },
                )
                when (start) {
                    LoginGate.Start.LOBBY -> Unit
                    LoginGate.Start.SIGN_IN -> state.update { it.copy(loginGate = true) }
                    LoginGate.Start.GAME_STEP -> state.update { it.copy(gameStep = true) }
                    LoginGate.Start.SESSION_LOST -> {
                        leaveToLogin()
                        notice(tr("Сессия истекла — войди заново"), isError = true)
                    }
                }
            }
            state.update { it.copy(profilesLoaded = true) }
            withContext(Dispatchers.IO) { container.millidaAuth.pendingLogin() }?.let(::resumeMillidaLogin)
            container.telemetry.appStarted()
            refreshVersions()
            refreshRenderers()
            refreshRuntimeManifest()
            if (signedIn) refreshPortal()
        }
        viewModelScope.launch {
            combine(appResumed, state.map { it.millidaSignedIn }) { resumed, signedIn -> resumed && signedIn }
                .distinctUntilChanged()
                .collectLatest { active ->
                    while (active) {
                        if (!refreshCounters()) break
                        delay(COUNTERS_PERIOD_MS)
                    }
                }
        }
        viewModelScope.launch {
            appResumed.collectLatest { resumed ->
                val telemetry = container.telemetry
                if (!resumed) {
                    telemetry.flushSoon()
                    return@collectLatest
                }
                withContext(Dispatchers.IO) {
                    val crash = RuntimeSession.nativeCrash(container.layout.runtimes)?.lastModified()?.takeIf { it > 0 }
                    val runtimes = container.layout.runtimes
                    telemetry.settleLostGame(GameProcess.alive(getApplication()), crash, onCleaned = ::adviseBatterySettings) { since ->
                        // A game that called System.exit after a crash leaves its own report, which names the
                        // failure better than the session tail, so it goes first.
                        val report = runCatching { lostGameCrashReport(since) }.getOrNull()
                        val session = RuntimeSession.lastSessionLog(runtimes)
                            ?.takeIf { it.lastModified() >= since }
                            ?.let { log -> container.gameLogs.tail(log, LOST_GAME_LOG_LINES) }
                        listOfNotNull(report, session)
                            .filter { it.isNotBlank() }
                            .takeIf { it.isNotEmpty() }
                            ?.let { parts ->
                                // The same masks as a reported end: the player's nicks and build names stay home.
                                val masks = state.value.accounts.map { it.nick to "<nick>" } +
                                    state.value.profiles.map { it.name to "<build>" }
                                ReportRedaction.clean(parts.joinToString(System.lineSeparator() + System.lineSeparator()), masks)
                            }
                    }
                    telemetry.reportGameExits()
                }
                while (true) {
                    withContext(Dispatchers.IO) { telemetry.flush() }
                    delay(TelemetryCore.FLUSH_MS)
                }
            }
        }
        // A signed-in launcher's heartbeat rides inside the presence beat (SocialModel); a guest's goes alone.
        viewModelScope.launch {
            combine(appResumed, state.map { it.millidaSignedIn }) { resumed, signedIn -> resumed && !signedIn }
                .distinctUntilChanged()
                .collectLatest { guest ->
                    while (guest) {
                        withContext(Dispatchers.IO) { container.telemetry.beatAlone(BeatState.IDLE) }
                        delay(GUEST_BEAT_MS)
                    }
                }
        }
        viewModelScope.launch {
            combine(appResumed, state.map { it.millidaSignedIn }) { resumed, signedIn -> resumed to signedIn }
                .distinctUntilChanged()
                .collectLatest { (resumed, signedIn) ->
                    if (!signedIn) shop.prime(false) else if (resumed) shop.prime(true)
                }
        }
        viewModelScope.launch {
            state.map { it.millidaSignedIn }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    millidaShelf.signInChanged()
                    premium.signInChanged()
                    aiBuilder.loadQuota()
                    if (!it) milli.signedOut()
                    if (!it) party.signedOut()
                }
        }
        viewModelScope.launch {
            // Replies to the player's bug reports: once per start, after the first sign-in seen.
            state.map { it.millidaSignedIn }.first { it }
            support.checkBugReplies()
        }
        viewModelScope.launch {
            state.map { it.profilesLoaded to it.activeProfileId }
                .distinctUntilChanged()
                .collectLatest { (loaded, id) -> if (loaded) prefs.activeProfileId = id.orEmpty() }
        }
    }

    private val history = ArrayDeque<Screen>()
    private var catalogReturn: List<Screen>? = null

    /** Called by the activity: the badge counters are refreshed only while the launcher is on screen. */
    fun setResumed(resumed: Boolean) {
        appResumed.value = resumed
        if (resumed) millidaShelf.onResumed()
        if (resumed) premium.onResumed()
        if (resumed) resumeReadyUpdate()
        ambient.onResumed(resumed)
    }

    /**
     * A `millida://` address from the site. Nothing starts by itself: an install
     * opens the pack's sheet, a code opens its preview, a server asks first -
     * any page can fire such a link.
     */
    fun handleLink(raw: String?) {
        val link = MillidaLinks.parse(raw)
        if (link == null) {
            notice(tr("Ссылка не распознана — открой её на сайте ещё раз"), isError = true)
            return
        }
        when (link) {
            is MillidaLink.Join -> state.update { it.copy(linkJoin = link) }
            is MillidaLink.Pack -> {
                open(Screen.PACKS)
                previewPack(link.code)
            }
            is MillidaLink.Project -> openCatalogItem(
                if (link.modpack) CatalogTab.MODPACKS else CatalogTab.MODS,
                CatalogItem(projectId = link.slug, slug = link.slug, title = link.slug, source = CatalogSource.MODRINTH),
            )
            is MillidaLink.Install -> openInstallLink(link)
            is MillidaLink.Invite -> {
                open(Screen.FRIENDS)
                social.offerInviteCode(link.code)
            }
            is MillidaLink.Screen -> open(
                when (link.target) {
                    "shop" -> Screen.SHOP
                    "skins" -> Screen.SKINS
                    "hosting" -> Screen.HOSTING
                    "servers" -> Screen.SERVERS
                    "plus" -> Screen.PLUS
                    else -> Screen.FRIENDS
                },
            )
            is MillidaLink.Chat -> openChat(ChatTarget.Dm(link.userId))
            is MillidaLink.NewBuild -> {
                open(Screen.HOME)
                lobby.requestCreate(link.version, link.loader, link.name)
            }
            // A party shares a launch: joining by link always asks first.
            is MillidaLink.Party -> {
                open(Screen.FRIENDS)
                party.askJoin(link.code)
            }
        }
    }

    // ---- Экраны сайта (WebView): мост отдаёт сюда то, что у приложения уже есть ----

    /** Ответ сервера как есть: экран сайта сам показывает ошибки API. Токен остаётся здесь. */
    suspend fun remoteApi(path: String, method: String, body: String?) = container.millidaAuth.raw(path, method, body)

    /** Сборки игрока для выбора «Для сборки»: имена, версии, загрузчики. */
    fun remoteProfiles(): Pair<List<Profile>, String?> {
        val s = state.value
        return s.profiles to s.profiles.firstOrNull { it.id == s.activeProfileId }?.name
    }

    /**
     * Экран сайта просит поставить материал: дальше обычный путь приложения (карточка, выбор сборки, подтверждение).
     * Нативный Каталог открывается поверх экрана сайта, пока игрок не уйдёт с вкладки.
     */
    fun installFromRemote(section: String, slug: String, name: String?, source: String?, cfid: Int?, build: String?) {
        build?.let { wanted -> state.value.profiles.firstOrNull { it.name == wanted || it.id == wanted }?.let(::selectBuild) }
        state.update { it.copy(nativeCatalog = true) }
        val foreign = source == "modrinth" || source == "curseforge"
        if (foreign) {
            val tab = LINK_TABS[section] ?: if (section == "modpacks") CatalogTab.MODPACKS else null
            if (tab == null) {
                notice(tr("Этот раздел на телефоне не ставится"), isError = true)
                return
            }
            val cf = source == "curseforge"
            openCatalogItem(
                tab,
                CatalogItem(
                    projectId = if (cf) cfid?.toString() ?: slug else slug,
                    slug = slug,
                    title = name ?: slug,
                    source = if (cf) CatalogSource.CURSEFORGE else CatalogSource.MODRINTH,
                ),
            )
        } else {
            openInstallLink(MillidaLink.Install(section, slug, name = name))
        }
    }

    fun joinFromRemote(address: String, name: String, version: String?) =
        playServer(address, name, listOfNotNull(version?.takeIf { it.isNotBlank() }))

    /** Путь сайта, который экран сайта не разобрал сам: вкладка приложения, если она есть, иначе браузер. */
    fun navigateFromRemote(path: String) {
        val p = path.substringBefore('?').substringBefore('#').trimEnd('/')
        when {
            p.isEmpty() -> open(Screen.HOME)
            p.startsWith("/hosting") -> open(Screen.HOSTING)
            p.startsWith("/catalog") || p.startsWith("/mods") -> {
                state.update { it.copy(nativeCatalog = false) }
                open(Screen.CATALOG)
            }
            p.startsWith("/skins") -> open(Screen.SKINS)
            p.startsWith("/shop") || p.startsWith("/store") -> open(Screen.SHOP)
            p.startsWith("/servers") || p.startsWith("/rating") -> open(Screen.SERVERS)
            else -> RemoteUiBridgeRules.sitePath(path)?.let { openLink(getApplication<Application>(), it) }
        }
    }

    fun openExternalFromRemote(url: String) {
        if (RemoteUiBridgeRules.externalAllowed(url)) openLink(getApplication<Application>(), url)
    }

    fun toastFromRemote(message: String, isError: Boolean) = notice(message, isError)

    fun confirmLinkJoin() {
        val ask = state.value.linkJoin ?: return
        state.update { it.copy(linkJoin = null) }
        playServer(ask.address, ask.name, ask.versions)
    }

    fun dismissLinkJoin() = state.update { it.copy(linkJoin = null) }

    private fun openInstallLink(link: MillidaLink.Install) {
        val tab = LINK_TABS[link.section]
        when {
            link.section == MillidaShelfModel.SECTION -> {
                open(Screen.CATALOG)
                state.update { it.copy(nativeCatalog = true) }
                catalogModel.setTab(CatalogTab.MODPACKS)
                millidaShelf.openFromLink(link)
            }
            tab != null -> millidaShelf.openContentLink(link, native = { item -> openNativeItem(tab, item) }) { item ->
                openCatalogItem(tab, item)
            }
            link.section == "skins" || link.section == "capes" -> {
                open(Screen.SKINS)
                notice(tr("На телефоне это по ссылке пока не надевается — выбери во вкладке «Персонаж»"), tone = ToastTone.Info)
            }
            else -> notice(
                tr("«{slug}» на телефоне не ставится — поставь через Millida Launcher на компьютере", link.slug),
                isError = true,
            )
        }
    }

    /** A file an author uploaded to us: the build it goes into is confirmed first, nothing starts by itself. */
    private fun openNativeItem(tab: CatalogTab, item: MillidaItem) {
        val kind = tab.millida ?: return
        open(Screen.CATALOG)
        state.update { it.copy(nativeCatalog = true) }
        catalogModel.setTab(tab)
        millidaContent.askFromLink(item, kind)
    }

    private fun openCatalogItem(tab: CatalogTab, item: CatalogItem) {
        open(Screen.CATALOG)
        state.update { it.copy(nativeCatalog = true) }
        catalogModel.setTab(tab)
        catalogModel.openDetail(item)
    }

    /**
     * A sub-screen returns to the screen that opened it, a tab returns to HOME,
     * and HOME answers false so the activity finishes.
     */
    fun back(): Boolean {
        val current = state.value.screen
        val trail = catalogReturn
        catalogReturn = null
        if (current == Screen.CATALOG && trail != null && state.value.openedProfile != null) {
            history.clear()
            history.addAll(trail)
            state.update { it.copy(screen = Screen.BUILD) }
            return true
        }
        if (current == Screen.HOME) {
            history.clear()
            return false
        }
        val target = if (current.isRoot) {
            history.clear()
            Screen.HOME
        } else {
            history.removeLastOrNull() ?: rootTabOf(current)
        }
        state.update { it.copy(screen = target, nativeCatalog = false) }
        return true
    }

    /** Whether [back] from the screen on show lands in the lobby, without going there. */
    fun backLeadsHome(): Boolean {
        val current = state.value.screen
        if (current == Screen.CATALOG && catalogReturn != null && state.value.openedProfile != null) return false
        if (current == Screen.HOME || current.isRoot) return true
        return (history.lastOrNull() ?: rootTabOf(current)) == Screen.HOME
    }

    fun openCatalogFromBuild() {
        val trail = history.toList()
        val fromBuild = state.value.screen == Screen.BUILD && state.value.openedProfile != null
        open(Screen.CATALOG)
        if (fromBuild) catalogReturn = trail
    }

    fun open(screen: Screen) {
        catalogReturn = null
        val current = state.value.screen
        when {
            screen.isRoot -> history.clear()
            current != screen -> history.addLast(current)
        }
        while (history.size > HISTORY_LIMIT) history.removeFirst()
        state.update { it.copy(screen = screen, nativeCatalog = it.nativeCatalog && screen == Screen.CATALOG) }
        if (current != screen) {
            container.telemetry.track(
                TelemetryType.SCREEN_VIEW,
                EventData().put("screen", screen.name.lowercase()).put("from", current.name.lowercase()).build(),
            )
        }
        if (screen == Screen.SERVERS && state.value.servers.isEmpty()) loadServers(reset = true)
        if (screen == Screen.SERVERS && state.value.serverVersions.isEmpty()) loadServerVersions()
        if (screen == Screen.SKINS && state.value.gameProfile == null) loadSkins()
        if (screen == Screen.BEDROCK || screen == Screen.MORE) refreshBedrock()
        if (screen == Screen.PACKS && state.value.myPacks.isEmpty()) loadMyPacks()
        if (screen == Screen.SKINS && state.value.textureLibrary.isEmpty()) loadTextures()
        if (screen == Screen.HOSTING && state.value.hosted.isEmpty()) refreshHosted()
        if (screen == Screen.SHOP) shop.open(state.value.millidaSignedIn)
    }

    /**
     * Another build's lists and plans are dropped on the way in: an update plan
     * left over from the previous build would be applied to this one's folder.
     */
    fun openBuild(profile: Profile) {
        loadBisect(profile)
        state.update { current ->
            val same = current.openedProfileId == profile.id
            current.copy(
                openedProfileId = profile.id,
                activeProfileId = profile.id,
                buildContent = if (same) current.buildContent else emptyList(),
                buildWorlds = if (same) current.buildWorlds else emptyList(),
                buildLog = if (same) current.buildLog else null,
                buildServers = if (same) current.buildServers else emptyList(),
                worldBackups = if (same) current.worldBackups else emptyList(),
                buildMeta = if (same) current.buildMeta else null,
                migratePlan = if (same) current.migratePlan else null,
                contentUpdatePlan = if (same) current.contentUpdatePlan else null,
                safetyReport = if (same) current.safetyReport else null,
            )
        }
        open(Screen.BUILD)
    }

    fun selectBuild(profile: Profile) {
        state.update { it.copy(activeProfileId = profile.id) }
    }

    fun retry(area: Area) {
        when (area) {
            Area.SERVERS -> loadServers(reset = true)
            Area.CATALOG -> catalogModel.reload()
            Area.FRIENDS -> loadFriends()
            Area.CABINET -> loadCabinet()
            Area.PACKS -> loadMyPacks()
            Area.HOSTING -> refreshHosted()
            Area.HOSTED_SERVER -> loadHostingDetails()
            Area.SKINS -> loadSkins()
            Area.BUILD -> refreshBuild()
            Area.SHOP -> shop.refresh()
            Area.ACCOUNT -> loadAccountDetails()
            Area.SHOTS -> loadShots()
        }
    }

    fun setBuildTab(tab: BuildTab) {
        state.update { it.copy(buildTab = tab) }
    }

    fun setBuildKind(kind: ContentKind) {
        state.update { it.copy(buildKind = kind) }
    }

    fun profileDirectory(profile: Profile): String = File(container.layout.profiles, profile.id).absolutePath

    fun refreshBuild() = viewModelScope.launch {
        val profile = state.value.openedProfile ?: return@launch
        val tab = state.value.buildTab
        val kind = state.value.buildKind
        if (tab == BuildTab.OPTIONS) {
            issueTicket(Area.BUILD)
            state.update { it.copy(loading = it.loading - Area.BUILD, errors = it.errors - Area.BUILD) }
        }
        when (tab) {
            BuildTab.OPTIONS -> Unit
            BuildTab.CONTENT, BuildTab.WORLDS, BuildTab.LOGS, BuildTab.SERVERS, BuildTab.SHOTS -> loadArea(Area.BUILD) { ticket ->
                val dir = container.profiles.directory(profile)
                when (tab) {
                    BuildTab.CONTENT -> {
                        val files = attempt { container.content.list(dir, kind) }
                        ticket.commit { it.copy(buildContent = files.getOrDefault(emptyList())) }
                        files.exceptionOrNull()?.let { throw it }
                    }

                    BuildTab.WORLDS -> {
                        val worlds = attempt { container.worlds.list(dir) }
                        val servers = attempt { container.serverList.list(dir) }
                        ticket.commit {
                            it.copy(buildWorlds = worlds.getOrDefault(emptyList()), buildServers = servers.getOrDefault(emptyList()))
                        }
                        servers.getOrNull()?.let { list -> if (ticket.current) pingServers(list.map { entry -> entry.address }) }
                        (worlds.exceptionOrNull() ?: servers.exceptionOrNull())?.let { throw it }
                    }

                    BuildTab.LOGS -> {
                        // A native crash never reaches the Kotlin handler, so its report is
                        // shown first: it is the only trace of that kind of failure.
                        val ownSession = state.value.profiles.maxByOrNull { it.lastPlayedAt }
                            ?.let { it.id == profile.id && it.lastPlayedAt > 0 } == true
                        val crash = if (ownSession) {
                            net.millida.launcher.runtime.GameSession.nativeCrash(container.layout.runtimes)
                        } else {
                            null
                        }
                        val session = if (ownSession) {
                            net.millida.launcher.runtime.GameSession.lastSessionLog(container.layout.runtimes)
                        } else {
                            null
                        }
                        val newest = container.gameLogs.files(dir).firstOrNull()
                        val parts = ArrayList<String>()
                        crash?.let { parts += container.gameLogs.tail(it, 120) }
                        session?.let { container.gameLogs.launcherLines(it) }?.takeIf { it.isNotBlank() }?.let { parts += it }
                        when {
                            session != null -> parts += container.gameLogs.tail(session)
                            newest != null -> parts += container.gameLogs.tail(newest)
                        }
                        val log = parts.joinToString(System.lineSeparator() + System.lineSeparator())
                            .takeIf { text -> text.isNotBlank() }
                        ticket.commit { it.copy(buildLog = log) }
                    }

                    BuildTab.SERVERS -> {
                        val list = container.serverList.list(dir)
                        ticket.commit { it.copy(buildServers = list) }
                        if (ticket.current) pingServers(list.map { entry -> entry.address })
                    }

                    BuildTab.SHOTS -> {
                        val shots = container.screenshots.list(profile.id)
                        ticket.commit { it.copy(shots = shots, shotsScope = profile.id) }
                    }

                    BuildTab.OPTIONS -> Unit
                }
            }
        }
    }

    fun toggleContent(file: ContentFile, force: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val dir = container.profiles.directory(profile)
            if (file.enabled && !force && file.kind == ContentKind.MOD) {
                // Switching off a mod others need stops them from starting: the player is asked first.
                val needs = runCatching { ModDependencies.dependents(File(dir, ContentKind.MOD.folder), file.name) }.getOrDefault(emptyList())
                if (needs.isNotEmpty()) {
                    state.update { it.copy(contentNeeded = ContentNeeded(file, needs)) }
                    return@guarded
                }
            }
            container.content.setEnabled(dir, file, !file.enabled)
        }
        refreshBuild()
    }

    fun dismissContentNeeded() = state.update { it.copy(contentNeeded = null) }

    // ---- «Найти мод, из-за которого вылет» (desktop bisect.rs) ----

    private fun bisectFile(profile: Profile) = File(container.profiles.directory(profile), ModBisect.STATE_FILE)

    /** The search survives leaving the screen and the app: its state lives in the build. */
    fun loadBisect(profile: Profile) = viewModelScope.launch(Dispatchers.IO) {
        val saved = runCatching { MojangJson.decodeFromString(BisectState.serializer(), bisectFile(profile).readText()) }.getOrNull()
        state.update { it.copy(bisect = saved?.let { s -> BisectUi(profile.id, s, nextOf(profile, s)) }) }
    }

    /**
     * One step of the search at a time. A second tap on «Найти» used to start a second search whose
     * snapshot was taken after the first had already turned half the mods off, so «Вернуть всё как было»
     * left them off; a double «Вылетело» advanced the search twice.
     */
    private var bisectJob: Job? = null

    private fun bisectStep(block: suspend () -> Unit) {
        if (bisectJob?.isActive == true) return
        bisectJob = viewModelScope.launch(Dispatchers.IO) { block() }
    }

    fun bisectStart() = bisectStep {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            // A search already under way (on screen or saved in the build) is not started over.
            if (state.value.bisect?.profileId == profile.id || bisectFile(profile).exists()) return@guarded
            val dir = container.profiles.directory(profile)
            val mods = container.content.list(dir, ContentKind.MOD)
            val enabled = mods.filter { it.enabled }
            val started = ModBisect.start(
                enabled.map { it.name.removeSuffix(DISABLED_SUFFIX) },
                enabled.associate { it.name.removeSuffix(DISABLED_SUFFIX) to it.title.ifBlank { it.name } },
            )
            if (started == null) {
                notice(tr("В сборке меньше двух включённых модов — искать не из чего"), isError = true)
                return@guarded
            }
            advanceBisect(profile, started)
        }
        refreshBuild()
    }

    fun bisectAnswer(crashed: Boolean) = bisectStep {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val current = state.value.bisect?.takeIf { it.profileId == profile.id } ?: return@guarded
            advanceBisect(profile, ModBisect.answer(current.state, crashed))
        }
        refreshBuild()
    }

    /** «Проверить без него»: the last suspect alone goes off for one more run. */
    fun bisectVerify() = bisectStep {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val current = state.value.bisect?.takeIf { it.profileId == profile.id } ?: return@guarded
            val graph = ModDependencies.graph(File(container.profiles.directory(profile), ContentKind.MOD.folder))
            val check = ModBisect.verify(current.state, graph)
            if (check == null) {
                notice(tr("Этот мод нужен другим включённым модам — без них его не проверить"), isError = true)
                return@guarded
            }
            applyBisect(profile, check.snapshot.toSet(), (check.crashing - check.testing.toSet()).toSet())
            bisectFile(profile).writeText(MojangJson.encodeToString(BisectState.serializer(), check))
            state.update { it.copy(bisect = BisectUi(profile.id, check, BisectNext.Test(check.testing))) }
        }
        refreshBuild()
    }

    /** Ends the search: the mods come back as before it, [disable] (the culprit) stays off. */
    fun bisectFinish(disable: String? = null) = bisectStep {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val current = state.value.bisect?.state
            if (current != null) applyBisect(profile, current.snapshot.toSet(), current.snapshot.toSet() - setOfNotNull(disable))
            bisectFile(profile).delete()
            state.update { it.copy(bisect = null) }
            notice(disable?.let { tr("«{mod}» выключен, остальные моды включены как были", current?.titles?.get(it) ?: it) } ?: tr("Моды сборки включены как до поиска"))
        }
        refreshBuild()
    }

    private fun nextOf(profile: Profile, saved: BisectState): BisectNext =
        if (saved.testing.isNotEmpty()) BisectNext.Test(saved.testing) else ModBisect.plan(saved, ModDependencies.graph(File(container.profiles.directory(profile), ContentKind.MOD.folder)))

    private fun advanceBisect(profile: Profile, from: BisectState) {
        val graph = ModDependencies.graph(File(container.profiles.directory(profile), ContentKind.MOD.folder))
        val next = ModBisect.plan(from, graph)
        val saved = from.copy(testing = (next as? BisectNext.Test)?.off.orEmpty())
        applyBisect(profile, saved.snapshot.toSet(), (saved.crashing - saved.testing.toSet()).toSet())
        bisectFile(profile).writeText(MojangJson.encodeToString(BisectState.serializer(), saved))
        state.update { it.copy(bisect = BisectUi(profile.id, saved, next)) }
    }

    /** Of the mods in [scope], exactly [on] are enabled afterwards; mods outside the search are not touched. */
    private fun applyBisect(profile: Profile, scope: Set<String>, on: Set<String>) {
        val dir = container.profiles.directory(profile)
        for (file in container.content.list(dir, ContentKind.MOD)) {
            val base = file.name.removeSuffix(DISABLED_SUFFIX)
            if (base !in scope) continue
            val want = base in on
            if (file.enabled != want) container.content.setEnabled(dir, file, want)
        }
    }

    fun deleteContent(file: ContentFile) = viewModelScope.launch(Dispatchers.IO) {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val dir = container.profiles.directory(profile)
            if (container.content.delete(dir, file)) {
                runCatching { PackOriginStore.forget(dir, "${file.kind.folder}/${file.name}") }
                notice(tr("Удалено: {name}", file.name))
            }
        }
        refreshBuild()
    }

    fun deleteWorld(world: WorldCard) = viewModelScope.launch(Dispatchers.IO) {
        guarded {
            val profile = state.value.openedProfile ?: return@guarded
            val dir = container.profiles.directory(profile)
            if (container.worlds.delete(dir, world.folder)) notice(tr("Мир удалён"))
        }
        refreshBuild()
    }

    fun renameProfile(profile: Profile, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            notice(tr("Название не может быть пустым"), isError = true)
            return
        }
        saveProfile(profile.copy(name = trimmed))
    }

    /**
     * A slider reports every frame of the drag. The value is shown at once and
     * written once the finger rests: parallel writes of the same file could
     * leave it broken, and a broken file costs every build.
     */
    fun setProfileMemory(profile: Profile, memoryMb: Int): Job {
        val base = state.value.profiles.firstOrNull { it.id == profile.id } ?: profile
        val updated = base.copy(memoryMb = memoryMb)
        state.update { current ->
            current.copy(profiles = current.profiles.map { if (it.id == updated.id) updated else it })
        }
        memorySaveJobs[updated.id]?.cancel()
        val job = viewModelScope.launch {
            delay(MEMORY_SAVE_DEBOUNCE_MS)
            patchProfile(updated.id) { it.copy(memoryMb = memoryMb) }
        }
        memorySaveJobs[updated.id] = job
        return job
    }

    fun setProfileRenderer(profile: Profile, rendererId: String) =
        saveProfile(profile.copy(rendererId = rendererId))

    /** Extra Java options typed by the player, cut to what the launch line can take. */
    fun setProfileJvmArgs(profile: Profile, typed: String) = viewModelScope.launch {
        val parsed = JvmOptions.parse(typed)
        if (parsed.rejected != null) {
            notice(tr("Не сохранено: {problem}", parsed.rejected), isError = true)
            return@launch
        }
        if (patchProfile(profile.id) { it.copy(extraJvmArgs = parsed.options) }) {
            notice(tr("Аргументы Java сохранены — подействуют со следующего запуска"))
        }

    }

    /**
     * Sodium, Iris and a light shader pack in one go, with the pack switched on.
     * A step that fails stops the rest: half a set gives a build that starts
     * without shaders and looks like the button did nothing.
     */
    fun installShaders(profile: Profile) = viewModelScope.launch {
        runTask(tr("Ставим шейдеры")) {
            if (!ShaderKit.supports(profile.loader)) {
                throw IOException(tr("Шейдерам нужен Fabric, Quilt или NeoForge — в «{name}» другой загрузчик", profile.name))
            }
            val dir = container.profiles.directory(profile)
            val mods = container.content.list(dir, ContentKind.MOD)
            suspend fun newest(projectId: String, loader: LoaderKind?, gameVersion: String?): CatalogVersion? =
                container.catalog.versionsFor(CatalogItem(projectId = projectId, source = CatalogSource.MODRINTH), gameVersion, loader).newestInstallable()
            val iris = newest(ShaderKit.IRIS, profile.loader, profile.gameVersion)
                ?: throw IOException(tr("Для Minecraft {gameVersion} с {loader} Iris пока не вышел — шейдеры поставить не на что", profile.gameVersion, profile.loader.label))
            if (!ShaderKit.hasSodium(mods)) {
                state.update { it.copy(progressNote = "Sodium", progress = 0f) }
                // Iris refuses any Sodium but the series it was built on («requires any 0.6.x of Sodium, but only the
                // wrong version is present»: 55 phones, 10.2026), so the Sodium Iris names wins over the newest one.
                val pinned = iris.dependencies.firstOrNull { it.projectId == ShaderKit.SODIUM && !it.versionId.isNullOrEmpty() }?.versionId
                val sodium = pinned?.let { id ->
                    container.catalog.versionsFor(CatalogItem(projectId = ShaderKit.SODIUM, source = CatalogSource.MODRINTH), profile.gameVersion, profile.loader)
                        .firstOrNull { it.id == id }
                } ?: newest(ShaderKit.SODIUM, profile.loader, profile.gameVersion)
                    ?: throw IOException(tr("Для Minecraft {gameVersion} нет Sodium — без него шейдеры на телефоне не потянут", profile.gameVersion))
                container.catalog.install(sodium, ContentKind.MOD, dir) { share -> state.update { it.copy(progress = share) } }
            }
            if (!ShaderKit.hasIris(mods)) {
                state.update { it.copy(progressNote = "Iris", progress = 0f) }
                container.catalog.install(iris, ContentKind.MOD, dir) { share -> state.update { it.copy(progress = share) } }
            }
            state.update { it.copy(progressNote = tr("Шейдерпак"), progress = 0f) }
            val pack = newest(ShaderKit.LIGHT_PACK, null, profile.gameVersion) ?: newest(ShaderKit.LIGHT_PACK, null, null)
                ?: throw IOException(tr("Шейдерпак сейчас не скачивается — попробуй позже"))
            val packFile = container.catalog.install(pack, ContentKind.SHADER, dir) { share -> state.update { it.copy(progress = share) } }
            ShaderKit.enable(dir, packFile.name)
            if (state.value.openedProfile?.id == profile.id) refreshBuild()

            notice(tr("Шейдеры включены. В игре: Настройки → Видео → Шейдеры, чтобы выбрать другой пак или выключить"))
        }
    }

    suspend fun buildFiles(profile: Profile, path: String): List<BuildFileEntry> =
        withContext(Dispatchers.IO) { container.buildFiles.list(container.profiles.directory(profile), path) }

    suspend fun deleteBuildFile(profile: Profile, path: String) =
        withContext(Dispatchers.IO) { container.buildFiles.delete(container.profiles.directory(profile), path) }

    suspend fun importBuildFile(profile: Profile, folder: String, uri: android.net.Uri): BuildFileEntry =
        withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val name = displayName(uri) ?: "file"
            val stream = resolver.openInputStream(uri) ?: throw IOException(tr("файл не открылся — выбери его ещё раз"))
            stream.use { container.buildFiles.importInto(container.profiles.directory(profile), folder, name, it) }
        }

    fun buildFile(profile: Profile, path: String): File = container.buildFiles.file(container.profiles.directory(profile), path)

    private fun displayName(uri: android.net.Uri): String? = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Two builds trade places on the home screen. */


    fun swapBuilds(first: Profile, second: Profile) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                profileWrites.withLock {
                    val profiles = container.profiles.swap(first.id, second.id)
                    state.update { it.copy(profiles = profiles) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w("millida", "порядок сборок не сохранился: ${error.message}")
            notice(tr("Порядок не сохранился — проверь свободное место и повтори"), isError = true)
        }
    }


    private fun saveProfile(profile: Profile) = viewModelScope.launch { persistProfile(profile) }

    /** Re-read under the lock, so the stamp never writes back a stale copy over a newer save. */
    private suspend fun stampPlayed(profileId: String) {
        try {
            withContext(Dispatchers.IO) {
                profileWrites.withLock {
                    val stored = container.profiles.load().firstOrNull { it.id == profileId } ?: return@withLock
                    val profiles = container.profiles.upsert(stored.copy(lastPlayedAt = System.currentTimeMillis()))
                    state.update { it.copy(profiles = profiles) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("millida", "время запуска сборки не записалось: ${error.message}")
        }
    }

    private suspend fun persistProfile(profile: Profile) {
        try {
            withContext(Dispatchers.IO) {
                profileWrites.withLock {
                    val profiles = container.profiles.upsert(profile)
                    state.update { it.copy(profiles = profiles) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w("millida", "сборка не сохранилась: ${error.message}")
            notice(tr("Настройки сборки не сохранились — проверь свободное место и повтори"), isError = true)
        }
    }

    /** True once the change is on disk; a build that is gone or a failed write is false. */
    private suspend fun patchProfile(id: String, change: (Profile) -> Profile): Boolean {
        return try {
            withContext(Dispatchers.IO) {
                profileWrites.withLock {
                    val stored = container.profiles.load().firstOrNull { it.id == id } ?: return@withLock false
                    val profiles = container.profiles.upsert(change(stored))
                    state.update { it.copy(profiles = profiles) }
                    true
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w("millida", "сборка не сохранилась: ${error.message}")
            notice(tr("Настройки сборки не сохранились — проверь свободное место и повтори"), isError = true)
            false
        }
    }

    private fun lostGameCrashReport(since: Long): String? {
        val played = container.profiles.load().maxByOrNull { it.lastPlayedAt }?.takeIf { it.lastPlayedAt > 0 } ?: return null
        val report = container.gameLogs.crashReports(container.profiles.directory(played)).firstOrNull()
            ?.takeIf { it.lastModified() >= since }
            ?: return null
        return report.bufferedReader().useLines { lines -> lines.take(LOST_GAME_REPORT_LINES).joinToString(System.lineSeparator()) }
    }

    fun consume(id: Long) {
        state.update { current -> current.copy(messages = current.messages.filterNot { it.id == id }) }
    }

    /** An empty id hands the choice back to the automatic pick; the list keeps showing its default. */
    fun setRenderer(id: String) {
        prefs.rendererId = id
        state.update { current ->
            current.copy(
                rendererId = id.ifEmpty { current.renderers.firstOrNull()?.id.orEmpty() },
                rendererAuto = id.isEmpty(),
            )
        }
    }


    fun setSensitivity(value: Float) {
        prefs.lookSensitivity = value
        state.update { it.copy(lookSensitivity = value) }
    }

    fun setMemoryOverride(mb: Int) {
        prefs.memoryOverrideMb = mb
        state.update { it.copy(memoryOverrideMb = mb) }
    }

    fun setRemoteUi(enabled: Boolean) {
        prefs.remoteUi = enabled
        state.update { it.copy(remoteUi = enabled) }
    }

    /** «Тестирование»: follow the beta channel too; the check runs at once so a waiting beta shows up. */
    fun setTesting(enabled: Boolean) {
        prefs.testing = enabled
        state.update { it.copy(testing = enabled) }
        checkUpdate()
    }

    fun setLiteMode(enabled: Boolean) {
        prefs.liteMode = enabled
        state.update { it.copy(liteMode = enabled) }
    }

    fun acceptLiteOffer() {
        val pending = state.value.liteOffer ?: return
        setLiteMode(true)
        state.update { it.copy(liteOffer = null) }
        play(pending.profile, pending.serverAddress)
    }

    fun declineLiteOffer() {
        val pending = state.value.liteOffer ?: return
        setLiteMode(false)
        state.update { it.copy(liteOffer = null) }
        play(pending.profile, pending.serverAddress)
    }

    fun cancelLiteOffer() {
        state.update { it.copy(liteOffer = null) }
    }

    fun setSafeGraphics(enabled: Boolean) {
        prefs.safeGraphics = enabled
        state.update { it.copy(safeGraphics = enabled) }
    }

    fun setWindowLayer(layer: String) {
        prefs.windowLayer = layer
        state.update { it.copy(windowLayer = layer) }
    }

    fun setServerQuery(query: String) = state.update { it.copy(serverQuery = query) }

    fun setServerVersion(version: String) {
        if (state.value.serverVersion == version) return
        state.update { it.copy(serverVersion = version) }
        loadServers(reset = true)
    }

    /** One reload for the whole reset: four setters in a row would fire four pages. */
    fun resetServerFilters() {
        state.update {
            it.copy(
                serverQuery = "",
                serverSort = RatingSort.RATING,
                serverLicense = LicenseFilter.ANY,
                serverVersion = "",
                serverCategory = "",
                serverOnline = "",
            )
        }
        loadServers(reset = true)
    }

    fun setServerCategory(category: String) {
        if (state.value.serverCategory == category) return
        state.update { it.copy(serverCategory = category) }
        loadServers(reset = true)
    }

    fun setServerOnline(online: String) {
        if (state.value.serverOnline == online) return
        state.update { it.copy(serverOnline = online) }
        loadServers(reset = true)
    }

    /** The version filter lists only branches that have servers; without the list the filter is hidden, not broken. */
    fun loadServerVersions() = viewModelScope.launch {
        runTask(tr("Читаем версии серверов"), silent = true) {
            val versions = container.rating.versions().newestFirst()
            state.update { it.copy(serverVersions = versions) }
        }
    }

    fun setServerSort(sort: RatingSort) {
        state.update { it.copy(serverSort = sort) }
        loadServers(reset = true)
    }

    fun setServerLicense(license: LicenseFilter) {
        state.update { it.copy(serverLicense = license) }
        loadServers(reset = true)
    }

    fun loadServers(reset: Boolean) = viewModelScope.launch {
        val snapshot = state.value
        val offset = if (reset) 0 else snapshot.servers.size
        loadArea(Area.SERVERS) { ticket ->
            val page = container.rating.servers(
                search = snapshot.serverQuery,
                sort = snapshot.serverSort,
                license = snapshot.serverLicense,
                version = snapshot.serverVersion.ifEmpty { null },
                category = snapshot.serverCategory.ifEmpty { null },
                minOnline = ServerFilters.minOnline(snapshot.serverOnline),
                offset = offset,
            )
            ticket.commit { current ->
                current.copy(
                    servers = if (reset) page.servers else current.servers + page.servers,
                    serversTotal = page.total,
                    serversFor = snapshot.serverFilterKey,
                )
            }
        }
    }

    private fun importedLabel(): String? = RuntimeImport.installed(container.layout)?.let { runtime ->
        "${runtime.renderer.label} · Java ${RuntimeImport.availableJava(container.layout).joinToString(", ")}"
    }

    /**
     * The pack that came inside the application. Unpacking is done once and
     * only when there is nothing installed yet: a player who already imported
     * their own pack must not have it replaced behind their back.
     */
    fun installBundledRuntime(force: Boolean = false) = viewModelScope.launch {
        if (!container.bundledRuntime) return@launch
        if (!force && RuntimeImport.installed(container.layout) != null) return@launch
        runTask(tr("Распаковываем рантайм — это один раз")) {
            withContext(Dispatchers.IO) {
                val source = container.openBundledRuntime()
                    ?: throw IllegalStateException(tr("встроенный рантайм не открылся"))
                source.use { stream ->
                    RuntimeImport.install(container.layout, stream) { name ->
                        state.update { it.copy(progressNote = name) }
                    }
                }
            }
            state.update { it.copy(importedRuntime = importedLabel()) }
            notice(tr("Рантайм готов — можно создавать сборку"))
        }
    }

    fun importRuntime(open: () -> java.io.InputStream?) = viewModelScope.launch {
        runTask(tr("Ставим рантайм из файла")) {
            withContext(Dispatchers.IO) {
                val stream = open() ?: throw IllegalStateException(tr("файл не открылся"))
                stream.use { source ->
                    RuntimeImport.install(container.layout, source, pinned = true) { name ->
                        state.update { it.copy(progressNote = name) }
                    }
                }
            }
            state.update { it.copy(importedRuntime = importedLabel()) }
            notice(tr("Рантайм установлен — можно запускать сборку"))
        }
    }

    fun dropRuntime() = viewModelScope.launch {
        runTask(tr("Удаляем рантайм")) {
            RuntimeImport.clear(container.layout)
            state.update { it.copy(importedRuntime = null) }
            notice(tr("Рантайм из файла удалён"))
        }
    }

    private suspend fun refreshVersions() {
        runTask(tr("Обновляем список версий"), silent = true) {
            val manifest = container.resolver.manifest()
            state.update { it.copy(versions = manifest.releases().take(120)) }
        }
    }

    /**
     * The catalogue decides offline whether an SDL3 pack can start, from the last
     * manifest this phone saw. A phone with a bundled runtime never asks for the
     * manifest otherwise, so it would not learn about components published later.
     * A failed refresh only keeps the previous copy, which is the same answer as before.
     */
    private fun refreshRuntimeManifest() = viewModelScope.launch {
        try {
            container.runtimeInstaller().cachedManifest()?.let { cached ->
                state.update { it.copy(phoneVersions = PhoneVersions(cached.phoneVersions)) }
            }
            val fresh = container.runtimeInstaller().manifest()
            state.update { it.copy(phoneVersions = PhoneVersions(fresh.phoneVersions)) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.i("millida", "манифест рантайма не обновился: ${failure.message}")
        }
    }

    private suspend fun refreshRenderers() {
        // The list is what the game will actually load: the manifest's layer, and the
        // pack's own only when the player pinned it or the manifest cannot be reached.
        val published = if (RuntimeImport.pinned(container.layout)) null else manifestRenderers()
        val all = published ?: RuntimeImport.renderers(container.layout).map { RendererCatalog.asEntry(it) }
        // Zink + Turnip is offered on Adreno 6xx/7xx only.
        val graphics = withContext(Dispatchers.Default) { GraphicsProbe.read(getApplication<Application>()) }
        val entries = RendererCatalog.visibleOn(all, graphics)
        state.update { current ->
            current.copy(
                renderers = entries,
                rendererId = current.rendererId.ifEmpty { entries.firstOrNull()?.id.orEmpty() },
            )
        }
    }

    private suspend fun manifestRenderers(): List<RuntimeManifest.RendererEntry>? = try {
        val declared = container.runtimeInstaller().manifest().renderers
        val unpacked = declared.firstOrNull()?.let { File(container.layout.runtimes, it.folder) }
        when {
            declared.isEmpty() -> null
            unpacked != null && unpacked.isDirectory -> RendererCatalog.offered(declared, unpacked, debugTurnipDirs(getApplication())).ifEmpty { declared }
            else -> declared
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.i("millida", "список рендереров из манифеста не получен: ${error.message}")
        null
    }

    private suspend fun refreshPortal() {
        runTask(tr("Читаем профиль Millida"), silent = true) {
            val profile = container.portal.profile()
            val privacy = runCatching { container.portal.privacy() }.getOrNull()
            val hosted = runCatching { container.hosting.servers() }.getOrDefault(emptyList())
            state.update { it.copy(portal = profile, privacy = privacy, hosted = hosted) }
        }
    }

    /** The friends screen's invisible switch reads the privacy alone, without the whole account page. */
    fun loadPrivacy() = viewModelScope.launch {
        if (state.value.privacy != null || !millidaReady()) return@launch
        attempt { container.portal.privacy() }.getOrNull()?.let { privacy -> state.update { it.copy(privacy = privacy) } }
    }

    /**
     * «Невидимка» (desktop InvisibleToggle): the activity privacy set to only me,
     * so friends see the player offline and without a last-seen time.
     */
    fun setInvisible(invisible: Boolean) = viewModelScope.launch {
        try {
            val updated = container.portal.updatePrivacy("showActivity", !invisible)
            state.update { it.copy(privacy = updated) }
            notice(if (invisible) tr("Невидимка: друзья видят тебя не в сети") else tr("Ты снова в сети для друзей"))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notice(tr("Не удалось сменить статус — попробуй ещё раз"), isError = true)
        }
    }

    fun togglePrivacy(field: String, value: Boolean) = viewModelScope.launch {
        runTask(tr("Сохраняем настройки приватности")) {
            val updated = container.portal.updatePrivacy(field, value)
            state.update { it.copy(privacy = updated) }
        }
    }

    override fun onCleared() {
        stopWaitingForWifi()
        downloadNotice.clear()
        ambient.close()
        container.telemetry.appExited()
        super.onCleared()
    }

    fun setDuoInvites(value: String) = viewModelScope.launch {
        runTask(tr("Сохраняем, кто может звать в эмоции вдвоём")) {
            val updated = container.portal.updateDuoInvites(value)
            state.update { it.copy(privacy = updated) }
        }
    }

    fun createProfile(name: String, gameVersion: String, loader: LoaderKind) = viewModelScope.launch {
        runTask(tr("Создаём сборку")) {
            try {
                createProfileNow(name, gameVersion, loader)
            } catch (error: Exception) {
                container.telemetry.failure(
                    TelemetryType.BUILD_CREATE,
                    error,
                    EventData().put("step", "create").put("mc", gameVersion).put("loader", loader.id).build(),
                )
                throw error
            }
        }
    }

    /**
     * Installs the build's version; when the files Forge builds on the phone are gone,
     * the loader is installed again once instead of being fetched from a server that
     * never had them.
     */
    private suspend fun installWithLoader(build: Profile) = try {
        container.installer.install(build.versionId) { stage -> publish(stage) }
    } catch (missing: LoaderFilesMissing) {
        val installer = container.loaderInstaller(build.loader) ?: throw missing
        state.update { it.copy(progressNote = tr("Загрузчик собран не полностью — ставим его заново"), progress = 0f) }
        if (installer is ForgeFamilyInstaller) {
            installer.install(build.gameVersion, build.loaderVersion) { step -> publishLoader(build.loader, step) }
        } else {
            installer.install(build.gameVersion, build.loaderVersion)
        }
        container.installer.install(build.versionId) { stage -> publish(stage) }
    }

    private suspend fun createProfileNow(name: String, gameVersion: String, loader: LoaderKind) {
        val id = container.profiles.newId(name)
        var versionId = gameVersion
        var loaderVersion = ""
        if (loader != LoaderKind.VANILLA) {
            val installer = container.loaderInstaller(loader)
                ?: throw IllegalStateException(tr("{label} пока не ставится", loader.label))
            val candidates = installer.versions(gameVersion)
            val chosen = candidates.firstOrNull { it.stable } ?: candidates.firstOrNull()
                ?: throw IllegalStateException(tr("{label} не выходил для {gameVersion} — выбери другую версию игры или другой загрузчик", loader.label, gameVersion))
            loaderVersion = chosen.version
            versionId = if (installer is ForgeFamilyInstaller) {
                installer.install(gameVersion, chosen.version) { step -> publishLoader(loader, step) }
            } else {
                installer.install(gameVersion, chosen.version)
            }
            state.update { it.copy(progressNote = "", progress = 0f) }
        }
        val profile = Profile(
            id = id,
            name = name.ifBlank { tr("Сборка {gameVersion}", gameVersion) },
            gameVersion = gameVersion,
            loader = loader,
            loaderVersion = loaderVersion,
            versionId = versionId,
        )
        container.profiles.directory(profile)
        val profiles = container.profiles.upsert(profile)
        state.update { it.copy(profiles = profiles) }
        container.telemetry.track(
            TelemetryType.BUILD_CREATE,
            EventData().put("mc", gameVersion).put("loader", loader.id).put("loaderVersion", loaderVersion.ifEmpty { "auto" }).build(),
        )
        notice(tr("Сборка «{name}» создана", profile.name))
    }

    fun deleteProfile(id: String) = viewModelScope.launch {
        runTask(tr("Удаляем сборку")) {
            val gone = state.value.profiles.firstOrNull { it.id == id }
            dropBuild(id)
            gone?.let {
                container.telemetry.track(
                    TelemetryType.BUILD_DELETE,
                    EventData().put("mc", it.gameVersion).put("loader", it.loader.id).build(),
                )
            }
            notice(tr("Сборка удалена"))
        }
    }

    private fun dropBuild(id: String) {
        val profile = state.value.profiles.firstOrNull { it.id == id }
        val profiles = container.profiles.remove(id)
        profile?.let { container.profiles.directory(it).deleteRecursively() }
        forgetBuildRecords(id)
        state.update {
            it.copy(
                profiles = profiles,
                openedProfileId = null,
                activeProfileId = it.activeProfileId.takeUnless { active -> active == id },
            )
        }
    }

    /**
     * Access to a protected pack is gone: the game closes, the player's worlds
     * and files are moved aside and the pack leaves the phone, so paid content
     * does not stay behind. A failed move keeps the build. Returns what the
     * player is told.
     */
    private suspend fun forfeitPack(profile: Profile, slug: String, reason: String): String {
        GameProcess.kill(getApplication<Application>())
        return try {
            withContext(Dispatchers.IO) {
                container.packs.stashPlayerFiles(profile, slug)
                dropBuild(profile.id)
            }
            tr("{reason}. Сборка удалена с телефона, а миры и твои файлы сохранены — они вернутся, когда установишь её снова", reason)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            tr("{reason}. Сборку не удалось убрать: {message}", reason, error.message)
        }
    }

    /**
     * A launcher-only server is joined by its own client pack: one press uses
     * the installed one or installs it from our catalogue, then starts it. The
     * pack's own launch decides how it reaches the server, as on the desktop.
     */
    private fun playOwnServer(own: OwnServer) {
        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) {
                container.packs.installedCatalogPack(state.value.profiles, own.pack)
            }
            val start: (Profile) -> Unit = { build ->
                state.update { it.copy(activeProfileId = build.id) }
                play(build)
            }
            if (installed != null) {
                start(installed)
                return@launch
            }
            millidaShelf.installAndPlay(
                slug = own.pack,
                title = own.title,
                reveal = {},
                play = start,
            )
        }
    }

    /** The build is already gone, so a leftover record is only clutter: it is logged, not reported as a failed delete. */
    private fun forgetBuildRecords(profileId: String) {
        listOf(
            runCatching { container.buildMeta.forget(profileId) },
            runCatching { container.playtime.forget(profileId) },
        ).mapNotNull { it.exceptionOrNull() }.forEach { error ->
            Log.w("millida", "сведения удалённой сборки не стёрлись: ${error.message}")
        }
    }

    /**
     * Joining a server is the same launch with one extra argument, so the button
     * on a server card leads to the game itself instead of to a copied address.
     */
    fun playOnAddress(address: String, name: String = "Millida") {
        OwnServers.of(null, address)?.let { own ->
            playOwnServer(own)
            return
        }
        if (isBedrockAddress(address)) {
            openBedrockServer(address, name)
            return
        }
        val profiles = state.value.profiles
        val profile = profiles.firstOrNull { it.id == state.value.activeProfileId }
            ?: profiles.firstOrNull()
        if (profile == null) {
            open(Screen.HOME)
            notice(tr("Сначала создай сборку — в неё и зайдёт игра"), isError = true)
            return
        }
        play(profile, address)
    }

    fun playServer(address: String, name: String, versions: List<String>, slug: String = "") {
        OwnServers.of(slug, address)?.let { own ->
            playOwnServer(own)
            return
        }
        if (address.isBlank()) {
            notice(tr("У сервера нет адреса — выбери другой"), isError = true)
            return
        }
        if (isBedrockAddress(address)) {
            playOnAddress(address, name)
            return
        }
        if (!lobby.beginJoin(address)) return
        viewModelScope.launch {
            // A sleeping Millida server wakes on join: say so, or the minute it takes reads as a hang.
            if (wakeOnJoin.wakes(address)) notice(tr("Сервер просыпается — вход займёт до минуты"))
        }
        container.telemetry.track(
            TelemetryType.SERVER_JOIN,
            if (slug.isNotEmpty()) {
                EventData().put("addr", address.take(64)).put("name", name.take(64)).put("slug", slug.take(80)).build()
            } else {
                EventData().put("rated", false).build()
            },
        )
        viewModelScope.launch {
            try {
                // A Millida hosting server can publish the pack its players need: join through it.
                if (skipPackFor != address && joinWithServerPack(address, name)) return@launch
                skipPackFor = null
                val releases = state.value.versions.map { it.id }
                val server = lobby.wantedVersions(address, versions, releases)
                val wanted = server.versions
                val snapshot = state.value
                val builds = if (server.modded) moddedJoinBuilds(snapshot.profiles, wanted) else joinableBuilds(snapshot.profiles)
                when (val plan = joinPlan(builds, snapshot.activeProfileId, wanted)) {
                    is JoinPlan.Launch -> joinServer(plan.build, address, name)
                    is JoinPlan.Switch -> {
                        notice(tr("Сервер на {0} — заходим сборкой «{name}»", wanted.joinToString(", "), plan.build.name))
                        joinServer(plan.build, address, name)
                    }
                    else -> lobby.askJoin(
                        JoinPrompt(
                            address = address,
                            serverName = name,
                            wanted = wanted,
                            plan = plan,
                            version = pickVersionForServer(snapshot.versions.map { it.id }, wanted),
                        ),
                    )
                }
            } finally {
                lobby.endJoin(address)
            }
        }
    }

    private val serverPack = net.millida.launcher.core.hosting.ServerPack(container.millidaAuth)

    /** True when the server's own pack decided the join (joined, asked or declined); false — the usual version pick. */
    private suspend fun joinWithServerPack(address: String, name: String): Boolean {
        val answer = serverPack.of(address) ?: return false
        val pack = answer.pack ?: return false
        if (!net.millida.launcher.core.hosting.ServerPack.installable(pack)) return false
        if (net.millida.launcher.core.hosting.ServerPack.byRevision(pack)) {
            // FTB and uploaded packs: the build made for this server, compared by the server's revision.
            val bound = serverPackBuilds()[answer.serverId]
            val built = bound?.let { b -> state.value.profiles.firstOrNull { it.id == b.profileId } }
            if (built != null && bound.revision == answer.revision) {
                joinServer(built, address, name)
                return true
            }
            state.update { it.copy(serverPackAsk = ServerPackAsk(address, name, pack, outdated = built, serverId = answer.serverId, revision = answer.revision)) }
            return true
        }
        val builds = withContext(Dispatchers.IO) {
            state.value.profiles.mapNotNull { profile ->
                PackOriginStore.read(container.profiles.directory(profile))?.let { profile to it }
            }
        }
        val have = builds.firstOrNull { (_, origin) -> origin.source == pack.source && origin.id == pack.projectId }
        if (have != null && (pack.versionId == null || have.second.versionId == pack.versionId)) {
            joinServer(have.first, address, name)
            return true
        }
        state.update { it.copy(serverPackAsk = ServerPackAsk(address, name, pack, outdated = have?.first)) }
        return true
    }

    /** «Поставить» / «Обновить и зайти»: the server's pack goes in, then the join. */
    fun confirmServerPack() {
        val ask = state.value.serverPackAsk ?: return
        state.update { it.copy(serverPackAsk = null) }
        val pack = ask.pack
        val title = net.millida.launcher.core.hosting.ServerPack.title(pack)
        catalogModel.runModpack(
            key = "server-pack:" + ask.address,
            title = title,
            onInstalled = { built -> joinServer(built, ask.address, ask.name) },
        ) { onStep ->
            val outdated = ask.outdated
            // FTB and uploaded packs have no update in place: a new revision installs as a new build, as on the desktop.
            val built = when {
                pack.source == "upload" -> container.packs.installServerPackFile(ask.serverId, pack.sha512.orEmpty(), pack.size ?: 0, pack.name, onProgress = onStep)
                pack.source == "ftb" -> container.packs.installFtbModpack(pack.projectId?.toLongOrNull() ?: 0, onProgress = onStep)
                outdated != null -> container.packs.update(outdated, pack.versionId, onProgress = onStep)
                pack.source == "curseforge" -> container.packs.installCurseForgeModpack(pack.projectId.orEmpty(), pack.versionId, onProgress = onStep)
                else -> container.packs.installModrinthModpack(pack.projectId.orEmpty(), pack.versionId, onProgress = onStep)
            }
            if (net.millida.launcher.core.hosting.ServerPack.byRevision(pack) && ask.serverId.isNotEmpty()) {
                rememberServerPackBuild(ask.serverId, net.millida.launcher.core.hosting.ServerPackBuild(built.id, ask.revision))
            }
            built
        }
    }

    private fun serverPackBuilds(): Map<String, net.millida.launcher.core.hosting.ServerPackBuild> =
        net.millida.launcher.core.hosting.ServerPack.decode(prefs.serverPackBuilds)

    private fun rememberServerPackBuild(serverId: String, build: net.millida.launcher.core.hosting.ServerPackBuild) {
        prefs.serverPackBuilds = net.millida.launcher.core.hosting.ServerPack.encode(serverPackBuilds() + (serverId to build))
    }

    /** «Зайти без неё» / «Зайти старой»: the usual join, without the server's pack. */
    fun skipServerPack() {
        val ask = state.value.serverPackAsk ?: return
        state.update { it.copy(serverPackAsk = null) }
        val old = ask.outdated
        if (old != null) joinServer(old, ask.address, ask.name) else playServerWithoutPack(ask.address, ask.name)
    }

    fun dismissServerPack() = state.update { it.copy(serverPackAsk = null) }

    private fun playServerWithoutPack(address: String, name: String) {
        skipPackFor = address
        playServer(address, name, emptyList())
    }

    @Volatile
    private var skipPackFor: String? = null

    fun joinServer(profile: Profile, address: String, name: String) {
        // The leader's join calls the party along; the others are asked, never started.
        party.leaderJoins(address, name, profile.gameVersion)
        lobby.dismissJoin()
        state.update { it.copy(activeProfileId = profile.id) }
        joinNames[address] = name
        play(profile, address)
    }

    fun createBuildAndJoin(version: String, address: String, serverName: String) {
        lobby.dismissJoin()
        val before = state.value.profiles.map { it.id }.toSet()
        val buildName = serverName.trim().take(16).let { if (it.isEmpty()) tr("Сборка {version}", version) else "$it $version" }
        viewModelScope.launch {
            createProfile(buildName, version, LoaderKind.VANILLA).join()
            val made = state.value.profiles.firstOrNull { it.id !in before && it.gameVersion == version }
                ?: return@launch
            joinServer(made, address, serverName)
        }
    }

    /**
     * Two ways lead into a Bedrock server, and the player owns the choice. With
     * no choice made the launcher takes the one that is ready, and sends the
     * player to the screen when neither is.
     */
    fun openBedrockServer(address: String, name: String = "Millida") {
        when (prefs.bedrockMode) {
            Prefs.BEDROCK_OFFICIAL -> playOnBedrockEdition(address, name)
            Prefs.BEDROCK_OWN -> playBedrockThroughBridge(address, name)
            else -> when {
                bedrockInstalled(getApplication()) -> playOnBedrockEdition(address, name)
                BedrockBridge(container.layout.root).installed() -> playBedrockThroughBridge(address, name)
                else -> {
                    refreshBedrock()
                    open(Screen.BEDROCK)
                    notice(tr("Выбери, чем открывать Bedrock-серверы"), tone = ToastTone.Info)
                }
            }
        }
    }

    /**
     * The Bedrock client is a separate application, so the launcher stops at
     * handing over the address - and says plainly when it cannot.
     */
    fun playOnBedrockEdition(address: String, name: String = "Millida") {
        val parsed = parseBedrockAddress(address)
        if (parsed == null) {
            notice(tr("Не разобрал адрес Bedrock: {address}", address), isError = true)
            return
        }
        when (playOnBedrock(getApplication(), name, parsed)) {
            BedrockHandoff.CONNECTED -> notice(tr("Открываю Bedrock: {parsed}", parsed))
            BedrockHandoff.ADDED -> notice(tr("Сервер сохранён в Bedrock — открой в игре «Серверы»"))
            BedrockHandoff.NOT_INSTALLED -> {
                refreshBedrock()
                open(Screen.BEDROCK)
                notice(tr("Официальный клиент не установлен"), isError = true)
            }
            BedrockHandoff.FAILED -> notice(tr("Bedrock-версия не открылась"), isError = true)
        }
    }

    fun installBedrockEdition() = openBedrockStore(getApplication())

    fun openBedrockEdition() {
        if (!openBedrockApp(getApplication())) notice(tr("Bedrock-версия не открылась"), isError = true)
    }

    fun bedrockReady(): Boolean = bedrockInstalled(getApplication())

    /** What is ready on this phone: the official client, our translator, or neither. */
    fun refreshBedrock() {
        val seq = bedrockSeq.incrementAndGet()
        viewModelScope.launch {
            val app = getApplication<Application>()
            val (official, installed, target) = withContext(Dispatchers.IO) {
                val bridge = BedrockBridge(container.layout.root)
                val ready = bridge.installed()
                Triple(bedrockInstalled(app), ready, if (ready) bridge.targetVersion() else "")
            }
            if (seq != bedrockSeq.get()) return@launch
            state.update {
                it.copy(
                    bedrockMode = prefs.bedrockMode,
                    bedrockOfficialReady = official,
                    bedrockBridgeReady = installed,
                    bedrockTargetVersion = target,
                )
            }
        }
    }

    fun closeLowMemoryNotice(hideForever: Boolean) {
        if (hideForever) prefs.lowMemoryNoticeHidden = true
        state.update { it.copy(lowMemoryNotice = null) }
    }

    fun confirmLowMemoryPlay() {
        val pending = state.value.lowMemoryPlay ?: return
        state.update { it.copy(lowMemoryPlay = null) }
        play(pending.profile, pending.serverAddress, memoryConfirmed = true)
    }

    fun cancelLowMemoryPlay() {
        state.update { it.copy(lowMemoryPlay = null) }
    }

    fun acceptMillidaModOffer() {
        val pending = state.value.millidaModOffer ?: return
        state.update { it.copy(millidaModOffer = null) }
        val installing = viewModelScope.launch(start = CoroutineStart.LAZY) {
            runTask(tr("Ставим мод Millida")) {
                try {
                    installMillidaMod(pending.profile)
                } catch (error: IOException) {
                    throw IOException(tr("Мод Millida не поставился ({message}) — игра запустится без него", error.message), error)
                }
            }
            loadCosmetics(pending.profile)
            playJob = null
            play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true)
        }
        playJob = installing
        installing.start()
    }

    fun declineMillidaModOffer() {
        val pending = state.value.millidaModOffer ?: return
        state.update { it.copy(millidaModOffer = null) }
        prefs.millidaModDeclined = prefs.millidaModDeclined + pending.profile.id
        play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true)
    }

    fun cancelMillidaModOffer() {
        state.update { it.copy(millidaModOffer = null) }
    }

    /**
     * Mods the build's own mods require and the folder lacks, each with the catalogue
     * version that fills the gap. Only libraries the launcher knows by their permanent
     * project id are offered: a name taken from a mod's description is not a project to
     * trust. The rest, and what was already tried for this build, is left to the loader.
     */
    private suspend fun installableMissingMods(profile: Profile): List<InstallableMod> {
        val mods = File(container.profiles.directory(profile), "mods")
        val tried = missingModsTried[profile.id].orEmpty()
        val missing = withContext(Dispatchers.IO) {
            val signature = folderSignature(profile, mods)
            if (PreLaunchCache.cleanFor(prefs.cleanScan(profile.id, "missing"), signature)) {
                return@withContext emptyList()
            }
            val found = when (profile.loader) {
                LoaderKind.FABRIC -> ModDependencies.missing(mods)
                LoaderKind.FORGE, LoaderKind.NEOFORGE -> ModCompat.missingForge(mods, profile.loader)
                else -> emptyList()
            }
            if (found.isEmpty()) prefs.setCleanScan(profile.id, "missing", signature)
            found
        }
        return missing.take(MISSING_MODS_MAX).mapNotNull { mod ->
            val project = mod.projectId?.takeUnless { it in tried } ?: return@mapNotNull null
            val item = CatalogItem(projectId = project, source = CatalogSource.MODRINTH)
            val version = try {
                container.catalog.versions(item, profile.gameVersion, profile.loader).newestInstallable()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (unavailable: Exception) {
                null
            }
            version?.let { InstallableMod(mod, it.copy(projectId = project)) }
        }
    }

    /** Puts the libraries the build lacks in by itself (Fabric API and the like), then starts the game again. */
    private fun installMissingMods(pending: PendingMissingMods) {
        val installing = viewModelScope.launch(start = CoroutineStart.LAZY) {
            runTask(tr("Ставим недостающие моды")) {
                val dir = container.profiles.directory(pending.profile)
                val failed = ArrayList<String>()
                for (mod in pending.mods) {
                    missingModsTried[pending.profile.id] = missingModsTried[pending.profile.id].orEmpty() + mod.version.projectId
                    try {
                        container.catalog.install(mod.version, ContentKind.MOD, dir)
                    } catch (error: IOException) {
                        failed += mod.missing.name
                    }
                }
                if (failed.isNotEmpty()) {
                    throw IOException(tr("Не поставились: {0} — поставь их в каталоге сборки", failed.joinToString(", ")))
                }
            }
            playJob = null
            play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true)
        }
        playJob = installing
        installing.start()
    }

    /** Switches off the mods that would stop the game and starts it. */
    fun disableProblemMods() {
        val pending = state.value.modProblems ?: return
        state.update { it.copy(modProblems = null) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                pending.problems.flatMap { it.disable }.distinct().forEach { jar ->
                    val target = File(jar.parentFile, jar.name + DISABLED_SUFFIX)
                    if (!target.exists()) jar.renameTo(target)
                }
            }
            play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true)
        }
    }

    fun playWithProblemMods() {
        val pending = state.value.modProblems ?: return
        state.update { it.copy(modProblems = null) }
        play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true)
    }

    fun cancelModProblems() {
        state.update { it.copy(modProblems = null) }
    }

    fun playOverCellular() {
        val pending = state.value.cellularPlay ?: return
        state.update { it.copy(cellularPlay = null) }
        play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true, networkChecked = true)
    }

    fun cancelCellularPlay() {
        state.update { it.copy(cellularPlay = null) }
    }

    private var wifiWait: android.net.ConnectivityManager.NetworkCallback? = null

    /** The start goes on by itself once an unmetered network is up; another start or leaving the app cancels it. */
    fun waitForWifiThenPlay() {
        val pending = state.value.cellularPlay ?: return
        state.update { it.copy(cellularPlay = null) }
        stopWaitingForWifi()
        val manager = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)
        if (manager == null) {
            notice(tr("Не получилось следить за сетью — запусти игру, когда подключишься к Wi-Fi"), isError = true)
            return
        }
        val request = android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            .build()
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                val self = this
                viewModelScope.launch(Dispatchers.Main) {
                    if (wifiWait !== self) return@launch
                    stopWaitingForWifi()
                    notice(tr("Wi-Fi есть — начинаем загрузку"), tone = ToastTone.Info)
                    play(pending.profile, pending.serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true, networkChecked = true)
                }
            }
        }
        val registered = runCatching { manager.registerNetworkCallback(request, callback) }.isSuccess
        if (!registered) {
            notice(tr("Не получилось следить за сетью — запусти игру, когда подключишься к Wi-Fi"), isError = true)
            return
        }
        wifiWait = callback
        notice(tr("Начнём загрузку «{name}», как только появится Wi-Fi", pending.profile.name), tone = ToastTone.Info)
    }

    private fun stopWaitingForWifi() {
        val callback = wifiWait ?: return
        wifiWait = null
        val manager = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)
        runCatching { manager?.unregisterNetworkCallback(callback) }
    }

    private fun meteredNetwork(): Boolean = !unmeteredNetwork()

    /** The game files a start would fetch; an estimate that fails counts as nothing to ask about. */

    private suspend fun downloadEstimate(profile: Profile): Long =
        runCatching { container.installer.missingBytes(profile.versionId) }
            .recoverCatching { container.installer.missingBytes(profile.gameVersion) }
            .getOrDefault(0L)

    /** The first-run answers leave once, only with the player's consent to statistics (desktop OnboardingSurvey). */
    fun sendSurvey(answers: Map<String, String>) {
        if (surveySent || answers.isEmpty() || !container.telemetry.enabled) return
        surveySent = true
        container.telemetry.track(
            TelemetryType.SCREEN_VIEW,
            EventData()
                .put("screen", "onboarding-survey")
                .put("heard", answers["heard"].orEmpty())
                .put("plays", answers["plays"].orEmpty())
                .put("license", answers["license"].orEmpty())
                .build(),
        )
    }

    private var surveySent = false

    fun finishOnboarding() {
        prefs.onboardingDone = true
        state.update { it.copy(onboarding = false) }
    }

    /** One background at a time, as on the desktop: an own picture replaces a live one. */
    fun setWallpaper(path: String) {
        prefs.wallpaperPath = path
        if (path.isNotEmpty()) prefs.liveWallpaper = LiveWallpaper.OFF
        state.update { it.copy(wallpaperPath = path, liveWallpaper = if (path.isNotEmpty()) LiveWallpaper.OFF else it.liveWallpaper) }
    }

    fun setLiveWallpaper(id: String) {
        prefs.liveWallpaper = id
        state.update { it.copy(liveWallpaper = prefs.liveWallpaper) }
    }

    fun setWallpaperMotion(on: Boolean) {
        prefs.wallpaperMotion = on
        state.update { it.copy(wallpaperMotion = on) }
    }

    /**
     * Caches are the launcher's own copies: downloads in flight, unpacked
     * temporaries, thumbnails. Games, builds and worlds are never touched here.
     */
    fun measureCache() = viewModelScope.launch {
        runTask(tr("Считаем кэш"), silent = true) {
            val size = directorySize(getApplication<Application>().cacheDir) +
                directorySize(container.layout.caches)
            val logs = OldLogs.size(container.layout.profiles)
            state.update { it.copy(cacheBytes = size, oldLogBytes = logs) }
        }
    }

    /**
     * The same mod in five builds is five copies of the same bytes. They are
     * collapsed into one file through hard links, so every build still has its
     * own file and none of them loses it.
     */
    fun scanDuplicates() = viewModelScope.launch {
        runTask(tr("Ищем одинаковые файлы")) {
            val report = container.dedupe.scan()
            state.update {
                it.copy(duplicateBytes = report.reclaimable, duplicateGroups = report.groups.size)
            }
            if (report.groups.isEmpty()) notice(tr("Одинаковых файлов не нашлось"), tone = ToastTone.Info)
        }
    }

    fun runDedupe() = viewModelScope.launch {
        runTask(tr("Склеиваем одинаковые файлы")) {
            container.dedupe.collectGarbage()
            val report = container.dedupe.scan()
            val result = container.dedupe.run(report)
            state.update { it.copy(duplicateBytes = 0, duplicateGroups = 0) }
            notice(
                if (result.failed > 0) {
                    tr("Освободили место, но {failed} файлов остались как были", result.failed)
                } else {
                    tr("Готово, склеено файлов: {linked}", result.linked)
                },
                isError = result.failed > 0,
            )
        }
    }

    /** Logs and crash reports older than two weeks in every build (desktop DiskUsage). */
    fun cleanOldLogs() = viewModelScope.launch {
        runTask(tr("Чистим…")) {
            val freed = withContext(Dispatchers.IO) { OldLogs.clean(container.layout.profiles) }
            state.update { it.copy(oldLogBytes = 0) }
            notice(tr("Освобождено: {size}", humanSize(freed)))
        }
    }

    fun clearCache() = viewModelScope.launch {
        runTask(tr("Чистим кэш")) {
            getApplication<Application>().cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            container.layout.caches.listFiles()?.forEach { it.deleteRecursively() }
            measureCache()
            notice(tr("Кэш очищен"))
        }
    }

    // --- Косметика Millida: без неё скин и плащ видны только в лаунчере ---

    fun loadCosmetics(profile: Profile) = viewModelScope.launch {
        runTask(tr("Проверяем косметику"), silent = true) {
            val state1 = container.millidaMod.state(profile)
            val diagnosis = container.millidaMod.diagnose(profile)
            state.update { it.copy(cosmetics = state1, skinDiagnosis = diagnosis) }
        }
    }

    fun installCosmetics(profile: Profile) = viewModelScope.launch {
        runTask(tr("Ставим косметику Millida")) {
            val result = installMillidaMod(profile)
            state.update { it.copy(cosmetics = result) }
            loadCosmetics(profile)
            notice(tr("Косметика в сборке: скин и плащ будут видны в игре"))
        }
    }

    /** Nothing to do when the catalogue cannot be read: the start then goes on as it is. */
    private suspend fun millidaModAction(profile: Profile, declined: Boolean): LaunchModAction = try {
        withContext(Dispatchers.IO) {
            val mod = container.millidaMod.state(profile)
            MillidaModOffer.onLaunch(
                mod,
                container.millidaMod.intact(profile, mod),
                declined,
                container.millidaMod.updateDue(profile, mod),
                MillidaModOffer.needsFabricApi(profile.loader.id) &&
                    !MillidaModOffer.hasFabricApi(container.content.list(container.profiles.directory(profile), ContentKind.MOD)),
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("millida", "мод Millida: состояние сборки не прочитано: ${error.message}")
        LaunchModAction.NONE
    }

    private fun updateMillidaModAndPlay(profile: Profile, serverAddress: String) {
        val updating = viewModelScope.launch(start = CoroutineStart.LAZY) {
            runTask(tr("Обновляем мод Millida")) {
                try {
                    withContext(Dispatchers.IO) { container.millidaMod.rememberUpdate(profile) }
                } catch (error: IOException) {
                    Log.w("millida", "мод Millida: попытка обновления не запомнилась: ${error.message}")
                }
                try {
                    installMillidaMod(profile)
                } catch (error: IOException) {
                    throw IOException(tr("Мод Millida не обновился ({message}) — игра запустится с прежней версией", error.message), error)
                }
            }
            loadCosmetics(profile)
            playJob = null
            play(profile, serverAddress, memoryConfirmed = true, modAnswered = true)
        }
        playJob = updating
        updating.start()
    }

    @Throws(IOException::class)
    private suspend fun installMillidaMod(profile: Profile): CosmeticsModState {
        val dir = container.profiles.directory(profile)
        val needsApi = MillidaModOffer.needsFabricApi(profile.loader.id) &&
            !MillidaModOffer.hasFabricApi(container.content.list(dir, ContentKind.MOD))
        if (needsApi) {
            val item = CatalogItem(projectId = MillidaModOffer.FABRIC_API_PROJECT, source = CatalogSource.MODRINTH)
            val api = MillidaModOffer.pickFabricApi(container.catalog.versions(item, profile.gameVersion, profile.loader))
                ?: throw IOException(tr("моду нужен Fabric API, а под {gameVersion} его в каталоге нет", profile.gameVersion))
            container.catalog.install(api.copy(projectId = MillidaModOffer.FABRIC_API_PROJECT), ContentKind.MOD, dir)
        }
        return container.millidaMod.install(profile) { share -> state.update { it.copy(progress = share) } }
    }

    fun repairCosmetics(profile: Profile) = viewModelScope.launch {
        runTask(tr("Чиним скин в игре")) {
            val result = container.millidaMod.repair(profile) { share -> state.update { it.copy(progress = share) } }
            state.update { it.copy(cosmetics = result) }
            loadCosmetics(profile)
            notice(tr("Готово, запусти сборку и проверь"))
        }
    }

    fun removeCosmetics(profile: Profile) = viewModelScope.launch {
        runTask(tr("Убираем косметику")) {
            val result = container.millidaMod.remove(profile)
            state.update { it.copy(cosmetics = result) }
            loadCosmetics(profile)
        }
    }

    fun setCosmeticsEnabled(profile: Profile, enabled: Boolean) = viewModelScope.launch {
        runTask(if (enabled) tr("Включаем косметику") else tr("Выключаем косметику")) {
            val result = container.millidaMod.setEnabled(profile, enabled)
            state.update { it.copy(cosmetics = result) }
            loadCosmetics(profile)
        }
    }

    // --- Свои серверы сборки ---

    fun addBuildServer(profile: Profile, name: String, address: String) = viewModelScope.launch {
        runTask(tr("Добавляем сервер")) {
            val list = container.serverList.add(container.profiles.directory(profile), name, address)
            state.update { it.copy(buildServers = list) }
        }
    }

    fun removeBuildServer(profile: Profile, address: String) = viewModelScope.launch {
        runTask(tr("Убираем сервер")) {
            val list = container.serverList.remove(container.profiles.directory(profile), address)
            state.update { it.copy(buildServers = list) }
        }
    }

    fun pinBuildServer(profile: Profile, address: String) = viewModelScope.launch {
        runTask(tr("Закрепляем сервер")) {
            val list = container.serverList.pin(container.profiles.directory(profile), address)
            state.update { it.copy(buildServers = list) }
        }
    }

    /**
     * The cache decides what actually goes out: a held answer, a request
     * already in flight for that address, or one more socket out of the few
     * allowed at a time.
     */
    fun pingServer(address: String, refresh: Boolean = false) = viewModelScope.launch {
        if (!refresh && state.value.serverStatuses.containsKey(address)) return@launch
        runTask(tr("Опрашиваем {address}", address), silent = true) {
            val status = container.serverStatuses.status(address, refresh)
            state.update { it.withPings(listOf(address), status?.let { answer -> mapOf(address to answer) }.orEmpty()) }
        }
    }

    /** The whole list in one go, so scrolling does not ask again for every row. */
    fun pingServers(addresses: List<String>, refresh: Boolean = false) = viewModelScope.launch {
        val wanted = addresses.filter { refresh || !state.value.serverStatuses.containsKey(it) }
        if (wanted.isEmpty()) return@launch
        runTask(tr("Опрашиваем серверы"), silent = true) {
            val answers = container.serverStatuses.statuses(wanted, refresh)
            state.update { it.withPings(wanted, answers) }
        }
    }

    // --- Миры ---

    fun loadWorldBackups(profile: Profile, folder: String) = viewModelScope.launch {
        runTask(tr("Читаем копии мира"), silent = true) {
            val list = container.worlds.backups(container.profiles.directory(profile), folder)
            state.update { current ->
                current.copy(worldBackups = current.worldBackups.filterNot { it.folder == folder } + list)
            }
        }
    }

    fun backupWorld(profile: Profile, folder: String) = viewModelScope.launch {
        runTask(tr("Делаем копию мира")) {
            container.worlds.backup(container.profiles.directory(profile), folder)
            loadWorldBackups(profile, folder)
            notice(tr("Копия мира готова"))
        }
    }

    fun restoreWorld(profile: Profile, backupFile: String) = viewModelScope.launch {
        runTask(tr("Возвращаем мир из копии")) {
            container.worlds.restoreBackup(container.profiles.directory(profile), backupFile)
            refreshBuild()
            notice(tr("Мир восстановлен"))
        }
    }

    fun deleteWorldBackup(profile: Profile, backupFile: String, folder: String) = viewModelScope.launch {
        runTask(tr("Удаляем копию")) {
            container.worlds.deleteBackup(container.profiles.directory(profile), backupFile)
            loadWorldBackups(profile, folder)
        }
    }

    fun duplicateWorld(profile: Profile, folder: String) = viewModelScope.launch {
        runTask(tr("Копируем мир")) {
            container.worlds.duplicate(container.profiles.directory(profile), folder)
            refreshBuild()
        }
    }

    fun renameWorld(profile: Profile, folder: String, name: String) = viewModelScope.launch {
        runTask(tr("Переименовываем мир")) {
            container.worlds.rename(container.profiles.directory(profile), folder, name)
            refreshBuild()
        }
    }

    /**
     * The archive is written beside the target and moved into place only when
     * it is whole, and the old file goes first: what reaches [onSuccess] is
     * always this export, never a leftover or a half-written zip.
     */
    fun exportWorldFile(profile: Profile, folder: String, target: File, onSuccess: (File) -> Unit): Job =
        viewModelScope.launch {
            val done = runTask(tr("Сохраняем мир файлом")) {
                val destination = target.absoluteFile
                val partial = File(destination.parentFile, destination.name + ".part")
                dropStale(destination)
                try {
                    partial.outputStream().use { stream ->
                        container.worlds.exportWorld(container.profiles.directory(profile), folder, stream)
                    }
                    if (!partial.renameTo(destination)) throw IOException(tr("файл мира не сохранился — проверь свободное место"))
                } catch (failure: Throwable) {
                    partial.delete()
                    throw failure
                }
                notice(tr("Мир сохранён"))
            }
            if (done) onSuccess(target.absoluteFile)
        }

    fun importWorld(
        profile: Profile,
        resolver: android.content.ContentResolver,
        uri: android.net.Uri,
    ) = viewModelScope.launch {
        runTask(tr("Ставим мир из файла")) {
            val name = lobby.displayName(resolver, uri)
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: tr("Мир из файла")
            val source = resolver.openInputStream(uri) ?: throw IOException(tr("файл не открылся — выбери zip с миром"))
            source.use { container.worlds.importWorld(container.profiles.directory(profile), it, name) }
            refreshBuild()
            notice(tr("Мир добавлен"))
        }
    }

    // --- Снимки ---

    /** The list is capped for the gallery, so the honest total is counted separately. */
    fun loadShots(profileId: String = "") = viewModelScope.launch {
        loadArea(Area.SHOTS) { ticket ->
            val shots = container.screenshots.list(profileId)
            val total = container.screenshots.count(profileId)
            ticket.commit { it.copy(shots = shots, shotsScope = profileId, shotsTotal = total) }
            if (profileId.isBlank()) state.update { it.copy(shotsAll = total) }
        }
    }

    // The gallery list is re-scoped by the build screen, so the hub keeps its own all-builds total.
    fun loadShotsCount() = viewModelScope.launch {
        val total = try {
            withContext(Dispatchers.IO) { container.screenshots.count() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unreadable: Exception) {
            return@launch
        }
        state.update { it.copy(shotsAll = total) }
    }

    /** Only the deleted frame leaves the list, so the all-builds gallery keeps the other builds' shots. */
    fun deleteShot(profileId: String, name: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Удаляем снимок")) {
            container.screenshots.delete(profileId, name)
            state.update { current ->
                val left = current.shots.filterNot { it.profileId == profileId && it.name == name }
                val removed = current.shots.size - left.size
                current.copy(shots = left, shotsTotal = (current.shotsTotal - removed).coerceAtLeast(0))
            }
        }
        if (done) loadShotsCount()
        if (done) onDone()
    }

    fun shotFile(profileId: String, name: String): java.io.File = container.screenshots.file(profileId, name)

    // --- Сборка: перенос, копия, группа, наиграно ---

    fun loadBuildMeta(profile: Profile) = viewModelScope.launch {
        runTask(tr("Читаем сведения о сборке"), silent = true) {
            state.update {
                it.copy(
                    buildMeta = container.buildMeta.of(profile.id),
                    playStats = container.playtime.stats(),
                )
            }
        }
    }

    fun setBuildGroup(profile: Profile, group: String) = viewModelScope.launch {
        runTask(tr("Меняем группу")) {
            val meta = container.buildMeta.setGroup(profile.id, group)
            state.update { it.copy(buildMeta = meta) }
        }
    }

    fun duplicateBuild(profile: Profile, withContent: Boolean) = viewModelScope.launch {
        runTask(tr("Копируем сборку")) {
            container.buildOps.duplicate(profile, withContent)
            reloadProfiles()
            notice(tr("Копия сборки готова"))
        }
    }

    fun planMigration(profile: Profile, gameVersion: String, loader: LoaderKind) = viewModelScope.launch {
        state.update { it.copy(migratePlan = null) }
        runTask(tr("Считаем перенос сборки")) {
            val plan = container.buildOps.migratePlan(profile, gameVersion, loader)
            state.update { it.copy(migratePlan = plan) }
        }
    }

    fun migrateBuild(profile: Profile, gameVersion: String, loader: LoaderKind) = viewModelScope.launch {
        runTask(tr("Переносим сборку")) {
            container.buildOps.migrate(profile, gameVersion, loader)
            state.update { it.copy(migratePlan = null) }
            reloadProfiles()
            notice(tr("Сборка перенесена в копию, исходная осталась на месте"))
        }
    }

    fun repairBuild(profile: Profile) = viewModelScope.launch {
        runTask(tr("Чиним сборку")) {
            container.buildOps.repair(profile, container.installer) { stage -> publish(stage) }
            notice(tr("Сборка проверена"))
        }
    }

    // --- Контент: обновления, зависимости, безопасность ---

    fun planContentUpdates(profile: Profile) = viewModelScope.launch {
        runTask(tr("Ищем обновления модов")) {
            val plan = container.contentUpdates.plan(profile, container.profiles.directory(profile))
            state.update { it.copy(contentUpdatePlan = plan) }
        }
    }

    fun applyContentUpdates(profile: Profile) = viewModelScope.launch {
        val plan = state.value.contentUpdatePlan ?: return@launch
        runTask(tr("Обновляем моды")) {
            val outcomes = container.contentUpdates.applyAll(container.profiles.directory(profile), plan)
            val failed = outcomes.filterNot { it.ok }
            state.update {
                it.copy(contentUpdatePlan = if (failed.isEmpty()) null else plan.copy(candidates = failed.map { outcome -> outcome.candidate }))
            }
            refreshBuild()
            if (failed.isEmpty()) {
                notice(tr("Моды обновлены"))
            } else {
                notice(
                    tr(
                        "Обновилось {0} из {size}. Не вышло: {1} — нажми «Обновить всё» ещё раз",
                        outcomes.size - failed.size,
                        outcomes.size,
                        failed.joinToString(", ") { it.candidate.title },
                    ),
                    isError = true,
                )
            }
        }
    }

    fun scanSafety(profile: Profile) = viewModelScope.launch {
        runTask(tr("Проверяем моды")) {
            val report = container.contentSafety.scan(profile, container.profiles.directory(profile))
            state.update { it.copy(safetyReport = report) }
        }
    }

    fun quarantineMods(profile: Profile) = viewModelScope.launch {
        val report = state.value.safetyReport ?: return@launch
        runTask(tr("Отключаем подозрительное")) {
            container.contentSafety.quarantine(container.profiles.directory(profile), report.toQuarantine())
            scanSafety(profile)
            refreshBuild()
        }
    }

    // --- Обновление лаунчера ---

    /**
     * The notes window belongs to the version that is already installed, so it
     * is answered from the package itself and not from the update channel.
     */
    fun openWhatsNewIfDue() = viewModelScope.launch {
        runTask(tr("Читаем, что нового"), silent = true) {
            val current = BuildConfig.VERSION_CODE.toLong()
            val seen = prefs.whatsNewShownFor.toLongOrNull() ?: 0
            val manifest = runCatching { container.updates.manifest() }.getOrNull() ?: return@runTask
            // The channel carries the notes of the version it publishes; they
            // are ours to show only once that version is the one installed.
            val published = manifest.buildFor()?.versionCode ?: 0
            val notes = if (published == current) ReleaseNotesParser.parse(manifest.notes) else ReleaseNotes()
            val decision = WhatsNewGate.evaluate(current, seen, notes)
            prefs.whatsNewShownFor = decision.seenToStore.toString()
            if (decision.show) state.update { it.copy(releaseNotes = notes) }
        }
    }

    fun closeWhatsNew() = state.update { it.copy(releaseNotes = null) }

    /** The start-up check stays quiet; a check the player asked for says when the channel did not answer. */
    fun checkUpdate(manual: Boolean = false) = viewModelScope.launch {
        if (!BuildConfig.SELF_UPDATE) {
            if (manual) StoreLinks.openRuStore(getApplication())
            return@launch
        }
        try {

            val verdict = withContext(Dispatchers.IO) {
                container.updates.check(
                    currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
                    deviceSdk = android.os.Build.VERSION.SDK_INT,
                )
            }
            val offer = !manual &&
                verdict is UpdateVerdict.Available &&
                prefs.updateOfferSkipped != verdict.release.versionCode
            state.update { it.copy(updateVerdict = verdict, updateOffer = it.updateOffer || offer) }
            if (!manual && verdict is UpdateVerdict.Available) backgroundUpdate(verdict.release)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("millida", "проверка обновления не удалась: ${error.message}")
            if (manual) notice(UpdateFaults.describe(error), isError = true)
        }
    }

    /** Package that is downloaded and verified, waiting for a moment to install. */
    private var readyUpdate: UpdateRelease? = null

    /** The player tapped «Обновить» and was sent to the "install unknown apps" switch. */
    private var installAwaitsPermission = false
    private var backgroundJob: kotlinx.coroutines.Job? = null

    private fun unmeteredNetwork(): Boolean {
        val manager = getApplication<android.app.Application>()
            .getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return !manager.isActiveNetworkMetered
    }

    /** Quiet download right after the start-up check; no tap, no task banner. */
    private fun backgroundUpdate(release: UpdateRelease) {
        if (readyUpdate?.versionCode == release.versionCode || backgroundJob?.isActive == true) return
        val allowed = UpdatePolicy.shouldDownloadInBackground(
            sizeBytes = release.size,
            unmetered = unmeteredNetwork(),
            postponed = prefs.updateOfferSkipped == release.versionCode,
        )
        if (!allowed) return
        backgroundJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { container.updates.download(release) }
                readyUpdate = release
                installReadyUpdate(manual = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("millida", "фоновая загрузка обновления не удалась: ${error.message}")
            }
        }
    }

    private fun resumeReadyUpdate() {
        val carried = UpdatePolicy.resumesInstall(
            sentToSettings = installAwaitsPermission,
            canInstall = SelfInstaller.canInstall(getApplication()),
        )
        if (carried) installAwaitsPermission = false
        installReadyUpdate(manual = carried)
    }

    /** Installs the downloaded package unless the game is running; asked again on return from the game. */
    private var installJob: kotlinx.coroutines.Job? = null

    private fun installReadyUpdate(manual: Boolean) {
        val release = readyUpdate ?: return
        installJob?.cancel()
        installJob = viewModelScope.launch { installVerified(release, manual) }
    }

    /** The digest of a 25 MB package takes seconds on a weak phone, so it is read off the main thread. */
    private suspend fun installVerified(release: UpdateRelease, manual: Boolean) {
        val app = getApplication<android.app.Application>()
        val verified = withContext(Dispatchers.IO) { container.updates.verify(release) }
        if (readyUpdate != release) return
        val moment = UpdatePolicy.installMoment(
            packageReady = verified,
            gameAlive = GameProcess.alive(app),
        )
        if (moment != InstallMoment.Install) return
        if (!UpdatePolicy.startsInstall(manual, silent = SelfInstaller.installsSilently(app))) return
        if (!SelfInstaller.canInstall(app)) {
            // never throw the player into settings uninvited
            if (manual) {
                installAwaitsPermission = true
                SelfInstaller.openInstallSettings(app)
                notice(tr("Разреши установку из лаунчера и вернись — обновление продолжится само"), isError = true)
            }
            return
        }
        readyUpdate = null
        if (SelfInstaller.install(app, container.updates.apkFile(release))) {
            state.update { it.copy(updateOffer = false) }
        } else {
            notice(tr("Система не открыла установку — повтори позже"), isError = true)
        }
    }

    fun downloadUpdate() = viewModelScope.launch {
        val verdict = state.value.updateVerdict
        val release = (verdict as? UpdateVerdict.Available)?.release ?: return@launch
        runTask(tr("Качаем обновление")) {
            backgroundJob?.join()
            if (readyUpdate?.versionCode != release.versionCode) {
                container.updates.download(release) { transfer ->
                    val total = transfer.totalBytes.takeIf { it > 0 } ?: release.size
                    val share = if (total > 0) transfer.doneBytes.toFloat() / total else 0f
                    state.update { it.copy(updateProgress = share.coerceIn(0f, 1f)) }
                }
                state.update { it.copy(updateProgress = 0f) }
                readyUpdate = release
            }
            if (GameProcess.alive(getApplication())) {
                notice(tr("Обновление скачано — поставится, когда выйдешь из игры"))
                state.update { it.copy(updateOffer = false) }
            } else {
                installReadyUpdate(manual = true)
            }
        }
    }

    fun postponeUpdate() {
        val release = (state.value.updateVerdict as? UpdateVerdict.Available)?.release
        if (release != null) prefs.updateOfferSkipped = release.versionCode
        installAwaitsPermission = false
        state.update { it.copy(updateOffer = false) }
    }

    // --- Облако сборок ---

    fun cloudStatus() = viewModelScope.launch {
        runTask(tr("Смотрим облако")) {
            state.update { it.copy(cloudStatus = container.cloud.status()) }
        }
    }

    fun cloudPush() = viewModelScope.launch {
        runTask(tr("Выгружаем сборки")) {
            val status = container.cloud.push()
            state.update { it.copy(cloudStatus = status) }
            notice(tr("Сборки выгружены в облако"))
        }
    }

    fun cloudPull(only: List<String>? = null) = viewModelScope.launch {
        runTask(tr("Забираем сборки")) {
            val report = container.cloud.pull(only)
            state.update { it.copy(cloudReport = report) }
            reloadProfiles()
            when {
                report.failed.isNotEmpty() -> notice(
                    tr("Не забралось {size}: {0} — повтори", report.failed.size, report.failed.first()),
                    isError = true,
                )
                report.installed.isNotEmpty() || report.updated.isNotEmpty() ->
                    notice(tr("Добавлено: {size}, обновлено: {size2}", report.installed.size, report.updated.size))
                only != null -> notice(tr("Этой сборки уже нет в облаке — нажми «Проверить»"), isError = true)
                report.skipped.isNotEmpty() -> notice(tr("Новых нет — {size} уже на телефоне", report.skipped.size))
                else -> notice(tr("В облаке пусто"))
            }
        }
    }

    // --- Модпаки ---

    fun loadMyPacks() = viewModelScope.launch {
        if (!millidaReady()) return@launch
        loadArea(Area.PACKS) { ticket ->
            val packs = container.packs.myPacks()
            ticket.commit { it.copy(myPacks = packs) }
        }
    }

    fun previewPack(code: String) = viewModelScope.launch {
        runTask(tr("Ищем пак по коду")) {
            state.update { it.copy(packPreview = container.packs.packPreview(code)) }
        }
    }

    fun installPackByCode(code: String) = viewModelScope.launch {
        runTask(tr("Ставим пак")) {
            container.packs.installByCode(code) { step -> publishPack(step) }
            container.telemetry.track(TelemetryType.BUILD_IMPORT, EventData().put("source", "code").build())
            state.update { it.copy(packPreview = null) }
            reloadProfiles()
            notice(tr("Пак установлен"))
        }
    }

    fun installPackFile(source: java.io.File) = viewModelScope.launch {
        runTask(tr("Ставим модпак из файла")) {
            container.packs.installFile(source) { step -> publishPack(step) }
            container.telemetry.track(TelemetryType.BUILD_IMPORT, EventData().put("source", "file").build())
            reloadProfiles()
            notice(tr("Модпак установлен"))
        }
    }

    fun sharePack(profile: Profile, summary: String = "", onDone: ((String) -> Unit)? = null) = viewModelScope.launch {
        var code = ""
        val done = runTask(tr("Готовим код сборки")) {
            code = container.packs.share(profile, summary).code
            loadMyPacks()
        }
        if (!done) return@launch
        if (onDone != null) onDone(code) else notice(tr("Код сборки: {code}", code))
    }

    /** A code handed out by mistake is taken back: the build no longer installs by it. */
    fun unsharePack(code: String) = viewModelScope.launch {
        val done = runTask(tr("Удаляем код сборки")) { container.packs.unshare(code) }
        if (!done) return@launch
        state.update { current -> current.copy(myPacks = current.myPacks.filterNot { it.code == code }) }
        notice(tr("Код {code} удалён — по нему сборка больше не ставится", code))
    }

    /** The old file is removed first, so a failed export can never pass for a finished one. */
    fun exportPack(profile: Profile, target: java.io.File, curseForge: Boolean = false, onSuccess: (File) -> Unit = {}): Job =
        viewModelScope.launch {
            var exported: File? = null
            val done = runTask(tr("Сохраняем сборку файлом")) {
                dropStale(target)
                exported = if (curseForge) {
                    container.packs.exportCurseForge(profile, target)
                } else {
                    container.packs.exportMrpack(profile, target)
                }

                notice(tr("Файл сборки готов: {name}", target.name))
            }
            val file = exported
            if (done && file != null) onSuccess(file)
        }

    // --- Хостинг ---

    val hostingTools = HostingToolsModel(
        container.hosting,
        viewModelScope,
        getApplication<Application>(),
        { text, isError -> notice(text, isError) },
        { event -> container.uiSoundPlayer.play(event) },
    )

    val hosting: HostingModel = HostingModel(
        client = container.hosting,
        wallet = container.wallet,
        scope = viewModelScope,
        notice = { text, isError -> notice(text, isError) },
        onServerChanged = { id ->
            if (state.value.hostingServerId == id) loadHostingDetails()
            refreshHosted()
        },
        onListChanged = { refreshHosted() },
    )

    fun openHostedServer(serverId: String) {
        state.update {
            it.copy(
                hostingServerId = serverId,
                hostingDetails = null,
                hostingStats = null,
                hostingEvents = emptyList(),
            )
        }
        hosting.select(serverId)
        open(Screen.HOSTING_MANAGE)
        loadHostingDetails()
    }

    fun loadHostingDetails(full: Boolean = true) = viewModelScope.launch {
        val id = state.value.hostingServerId
        if (id.isEmpty()) return@launch
        if (!millidaReady()) return@launch
        loadArea(Area.HOSTED_SERVER) { ticket ->
            val details = container.hosting.details(id)
            val stats = if (full) attempt { container.hosting.stats(id) }.getOrNull() else null
            val events = if (full) attempt { container.hosting.events(id) }.getOrNull() else null
            ticket.commit {
                if (it.hostingServerId != id) {
                    it
                } else {
                    it.copy(
                        hostingDetails = details,
                        hostingStats = stats ?: it.hostingStats,
                        hostingEvents = events ?: it.hostingEvents,
                    )
                }
            }
        }
    }

    // --- Друзья и переписка ---

    fun loadFriends() = viewModelScope.launch {
        markPending(Area.FRIENDS)
        if (!millidaReady()) {
            state.update { it.copy(loading = it.loading - Area.FRIENDS) }
            return@launch
        }
        friendsSeq.incrementAndGet()
        loadArea(Area.FRIENDS) { ticket ->
            val list = attempt { container.friends.friends() }
            val requests = attempt { container.friends.requests() }
            val dialogs = list.getOrNull()?.let { people -> attempt { container.friends.dialogs(people) } }
                ?: attempt { container.friends.dialogs() }
            ticket.commit { current ->
                val threads = dialogs.getOrDefault(current.dialogs)
                current.copy(
                    friends = list.getOrDefault(current.friends),
                    friendRequests = requests.getOrDefault(current.friendRequests),
                    dialogs = threads,
                    unreadMessages = container.friends.unreadTotal(threads),
                )
            }
            listOf(list, requests, dialogs).firstFailure()?.let { throw it }
        }
    }

    /**
     * The badge numbers only. A result that started before a full friends load
     * is dropped: it is older than what that load already put on screen.
     * False when the sign-in was refused, so the timer stops asking until the
     * next return to the app.
     */
    private suspend fun refreshCounters(): Boolean {
        val started = friendsSeq.incrementAndGet()
        val (requests, dialogs) = withContext(Dispatchers.IO) {
            attempt { container.friends.requests() } to attempt { container.friends.dialogs() }
        }
        state.update { current ->
            if (friendsSeq.get() != started) {
                current
            } else {
                val threads = dialogs.getOrDefault(current.dialogs)
                current.copy(
                    friendRequests = requests.getOrDefault(current.friendRequests),
                    dialogs = threads,
                    unreadMessages = container.friends.unreadTotal(threads),
                )
            }
        }
        val failure = listOf(requests, dialogs).firstFailure() ?: return true
        Log.w("millida", "счётчики друзей не обновились: ${failure.message}")
        if (!failure.isUnauthorized()) return true
        millidaReady()
        return false
    }

    fun addFriend(nickname: String) = social.addFriend(nickname)

    fun acceptFriend(requestId: String) = social.accept(requestId)

    fun declineFriend(requestId: String) = social.decline(requestId)

    fun removeFriend(userId: String) = social.remove(userId)

    fun openChat(target: ChatTarget) {
        state.update { it.copy(chatTarget = target) }
        open(Screen.CHAT)
        social.openThread(target)
    }

    /** An invite is the friend's move: a failure keeps the shelf as it was, nothing to retry by hand. */
    fun loadFriendServers() = viewModelScope.launch {
        if (!state.value.millidaSignedIn) return@launch
        val list = try {
            withContext(Dispatchers.IO) { container.hosting.playedServers() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return@launch
        }
        state.update { it.copy(friendServers = list) }
    }

    fun leaveFriendServer(id: String) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { container.hosting.leavePlayed(id) }
            state.update { s -> s.copy(friendServers = s.friendServers.filterNot { it.id == id }) }
            notice(tr("Вы вышли из команды сервера"))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notice(tr("Не получилось — попробуй ещё раз"), isError = true)
        }
    }

    /** Mojang's news feed, read once in three hours per run (desktop McNews). */
    val mcNews = net.millida.launcher.core.news.McNews(container.downloader)

    /** The shared wallpaper library (desktop WallpaperLibrary). */
    val wallpaperLibrary = net.millida.launcher.core.media.WallpaperLibrary(
        container.millidaAuth,
        net.millida.launcher.core.http.Downloader.shared(),
        net.millida.launcher.core.account.MILLIDA_API,
    )

    fun setChatFilter(on: Boolean) {
        prefs.chatFilter = on
        state.update { it.copy(chatFilter = on) }
    }

    fun chatRulesAccepted(): Boolean = prefs.chatRulesAccepted

    fun acceptChatRules() {
        prefs.chatRulesAccepted = true
    }

    fun openFriendProfile(userId: String) {
        openChat(ChatTarget.Dm(userId))
        social.showProfile(userId)
    }

    // --- Кабинет: кошелёк, достижения, новости ---

    fun loadCabinet() = viewModelScope.launch {
        markPending(Area.CABINET)
        if (!millidaReady()) {
            state.update { it.copy(loading = it.loading - Area.CABINET) }
            return@launch
        }
        loadArea(Area.CABINET) { ticket ->
            val balance = attempt { container.wallet.balance() }
            val history = attempt { container.wallet.history().items }
            val achievements = attempt { container.achievements.mine() }
            val news = attempt { container.news.feed().items }
            ticket.commit {
                it.copy(
                    wallet = balance.getOrDefault(it.wallet),
                    walletHistory = history.getOrDefault(it.walletHistory),
                    achievements = achievements.getOrDefault(it.achievements),
                    newsFeed = news.getOrDefault(it.newsFeed),
                )
            }
            listOf(balance, history, achievements, news).firstFailure()?.let { throw it }
        }
    }

    fun topUpUrl(): String = container.wallet.topUpUrl()

    // --- Библиотека текстур ---

    fun loadTextures() = viewModelScope.launch {
        runTask(tr("Читаем библиотеку скинов"), silent = true) {
            state.update { it.copy(textureLibrary = container.textures.list(TextureKind.SKIN)) }
        }
    }

    fun saveTexture(name: String, png: ByteArray, slim: Boolean, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Сохраняем скин")) {
            container.textures.save(TextureKind.SKIN, name, png, slim)
            loadTextures()
            notice(tr("Скин в библиотеке"))
        }
        if (done) onDone()
    }

    fun deleteTexture(file: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Удаляем скин")) {
            container.textures.delete(TextureKind.SKIN, file)
            loadTextures()
        }
        if (done) onDone()
    }

    /** The catalogue hands out an address, not a file: it is fetched and checked like any other. */
    fun importSkinByUrl(url: String, name: String = "", onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Забираем скин по ссылке")) {
            val imported = container.skinImport.byUrl(url)
            saveImportedSkin(imported, name.ifEmpty { imported.name })
            notice(tr("Скин в библиотеке"))
        }
        if (done) onDone()
    }

    fun importSkinByNick(nick: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Ищем скин игрока")) {
            val imported = container.skinImport.byNick(nick)
            saveImportedSkin(imported, imported.name)
            notice(tr("Скин {name} в библиотеке", imported.name))
        }
        if (done) onDone()
    }

    /** The arm model is read off the picture, so an imported slim skin is not worn with wide arms later. */
    private fun saveImportedSkin(imported: ImportedTexture, name: String) {
        container.textures.save(imported.kind, name, imported.bytes, slimArms(imported.bytes) ?: false)
        loadTextures()
    }

    private fun reloadProfiles() {
        state.update { it.copy(profiles = container.profiles.load()) }
    }

    /**
     * The service's time from /rubies/rules (public): the festive season follows it. Asked at start
     * and every half hour; without an answer the season the service confirmed keeps going until its end.
     */
    private fun watchFestive() = viewModelScope.launch {
        val rubies = net.millida.launcher.core.rubies.RubiesClient(container.millidaAuth)
        while (true) {
            val server = try {
                Festive.serverTime(withContext(Dispatchers.IO) { rubies.rules() }.now)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                null
            }
            if (server != null) prefs.festiveUntil = Festive.until(server)
            val scene = Festive.scene(server, prefs.festiveUntil, System.currentTimeMillis())
            state.update { it.copy(festive = scene) }
            ambient.setFestive(scene != null && prefs.festiveMusic)
            delay(if (server != null) FESTIVE_ASK_MS else FESTIVE_RETRY_MS)
        }
    }

    fun setFestiveSnow(on: Boolean) {
        prefs.festiveSnow = on
        state.update { it.copy(festiveSnow = on) }
    }

    fun setFestiveMusic(on: Boolean) {
        prefs.festiveMusic = on
        state.update { it.copy(festiveMusic = on) }
        ambient.setFestive(on && state.value.festive != null)
    }

    fun setTextScale(percent: Int) {
        prefs.textScale = percent
        state.update { it.copy(textScale = prefs.textScale) }
    }

    fun setHighContrast(on: Boolean) {
        prefs.highContrast = on
        state.update { it.copy(highContrast = on) }
    }

    fun setThemeMode(mode: String) {
        prefs.themeMode = mode
        state.update { it.copy(themeMode = mode) }
    }

    fun setAccentId(id: String) {
        prefs.accentId = id
        state.update { it.copy(accentId = id) }
    }

    fun setCustomAccent(hex: String) {
        if (!isCustomAccent(hex)) return
        val color = hex.lowercase()
        prefs.accentCustom = color
        prefs.accentId = color
        state.update { it.copy(accentId = color, accentCustom = color) }
    }

    fun setSoundMode(mode: String) {
        prefs.soundMode = mode
        val stored = prefs.soundMode
        state.update { it.copy(soundMode = stored) }
        if (stored != Prefs.SOUND_OFF) viewModelScope.launch { container.uiSoundPlayer.prepare() }
    }

    /** Writing on every slider pixel would hammer the settings file; [saveSoundVolume] writes once the finger lifts. */
    fun setSoundVolume(volume: Int) {
        state.update { it.copy(soundVolume = volume.coerceIn(0, 100)) }
    }

    fun saveSoundVolume() {
        prefs.soundVolume = state.value.soundVolume
    }

    private val hudStore by lazy { HudStore(container.layout) }

    fun loadControls() {
        viewModelScope.launch {
            val layout = withContext(Dispatchers.IO) { hudStore.load().layout }
            state.update { it.copy(controls = layout) }
        }
    }

    /** Changes the active layout and writes it at once: the game reads the file when it starts. */
    fun editControls(change: (HudLayout) -> HudLayout) {
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                val profiles = hudStore.load()
                val layout = change(profiles.layout)
                runCatching { hudStore.save(profiles.withLayout(layout)) }
                layout
            }
            state.update { it.copy(controls = next) }
        }
    }

    fun setAutoJump(enabled: Boolean) {
        prefs.autoJump = enabled
        state.update { it.copy(autoJump = enabled) }
    }

    fun setHaptics(enabled: Boolean) {
        prefs.haptics = enabled
        state.update { it.copy(haptics = enabled) }
    }

    fun setBedrockMode(mode: String) {
        prefs.bedrockMode = mode
        state.update { it.copy(bedrockMode = mode) }
    }

    fun installBedrockBridge() = viewModelScope.launch {
        val bridge = BedrockBridge(container.layout.root)
        if (bridge.installed()) {
            notice(tr("Наш переводчик уже установлен"))
            return@launch
        }
        runTask(tr("Ставим переводчик Bedrock")) {
            state.update { it.copy(bedrockBridgeProgress = 0.001f) }
            try {
                bridge.install(container.downloader) { done ->
                    state.update {
                        it.copy(bedrockBridgeProgress = (done.toFloat() / VIAPROXY_SIZE).coerceIn(0.001f, 1f))
                    }
                }
            } finally {
                state.update { it.copy(bedrockBridgeProgress = 0f) }
            }
            refreshBedrock()
            notice(tr("Переводчик готов: Bedrock-серверы открываются нашим клиентом"))
        }
    }

    fun removeBedrockBridge() = viewModelScope.launch {
        runTask(tr("Убираем переводчик")) {
            val bridge = BedrockBridge(container.layout.root)
            BedrockProxyService.stop(getApplication())
            bridge.jar.delete()
            refreshBedrock()
        }
    }

    /**
     * Our way in: the translator is started first and the game is pointed at
     * the phone itself. Waiting for the port is not politeness - a client that
     * knocks before the translator listens shows "connection refused", and the
     * player blames the launcher.
     */
    fun playBedrockThroughBridge(address: String, name: String = "Millida") {
        val parsed = parseBedrockAddress(address)
        if (parsed == null) {
            notice(tr("Не разобрал адрес Bedrock: {address}", address), isError = true)
            return
        }
        if (!BedrockBridge(container.layout.root).installed()) {
            open(Screen.BEDROCK)
            notice(tr("Сначала скачай наш переводчик Bedrock"), isError = true)
            return
        }
        val profile = state.value.profiles.firstOrNull { it.id == state.value.activeProfileId }
            ?: state.value.profiles.firstOrNull()
        if (profile == null) {
            open(Screen.HOME)
            notice(tr("Сначала создай сборку: в неё и зайдёт игра"), isError = true)
            return
        }
        viewModelScope.launch {
            var ready = false
            runTask(tr("Поднимаем перевод протокола")) {
                // A translator already running points at another server, and
                // nothing can re-aim a started virtual machine.
                BedrockProxyService.stop(getApplication())
                delay(600)
                BedrockProxyService.start(getApplication(), parsed.toString())
                ready = awaitProxy()
            }
            if (!ready) {
                BedrockProxyService.stop(getApplication())
                notice(tr("Переводчик не поднялся, журнал лежит в папке bedrock"), isError = true)
                return@launch
            }
            notice(tr("{name} через наш клиент: {host}", name, parsed.host))
            play(profile, BedrockProxyService.localAddress())
        }
    }

    private suspend fun awaitProxy(): Boolean = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + PROXY_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            val open = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(BEDROCK_PROXY_HOST, BEDROCK_PROXY_PORT), 500)
                    true
                }
            }.getOrDefault(false)
            if (open) return@withContext true
            delay(400)
        }
        false
    }

    fun setNicknameDraft(value: String) = state.update { it.copy(nicknameDraft = value) }

    fun consumeLink() = state.update { it.copy(linkUrl = "") }

    /** What the site knows about the account: read once and shown as it is. */
    fun loadAccountDetails() = viewModelScope.launch {
        if (!millidaReady()) return@launch
        loadArea(Area.ACCOUNT) { ticket ->
            val details = container.portal.details()
            val sessions = attempt { container.portal.sessions() }
            val privacy = attempt { container.portal.privacy() }
            ticket.commit {
                it.copy(
                    details = details,
                    sessions = sessions.getOrDefault(it.sessions),
                    privacy = privacy.getOrDefault(it.privacy),
                    nicknameDraft = it.nicknameDraft.ifEmpty { details.nickname },
                )
            }
            listOf(sessions, privacy).firstFailure()?.let { throw it }
        }
    }

    fun changeNickname() = viewModelScope.launch {
        val value = state.value.nicknameDraft.trim()
        if (value.length < 3) {
            notice(tr("Ник короче трёх знаков"), isError = true)
            return@launch
        }
        if (value == state.value.details?.nickname) return@launch
        runTask(tr("Меняем ник")) {
            val free = runCatching { container.portal.nicknameFree(value) }.getOrDefault(true)
            if (!free) throw IllegalStateException(tr("ник «{value}» занят", value))
            val details = container.portal.changeNickname(value)
            state.update { it.copy(details = details, nicknameDraft = details.nickname) }
            notice(tr("Ник теперь {value}", value))
        }
    }

    /**
     * Binding an account elsewhere happens in a browser: the launcher asks the
     * site for the address and hands the player over.
     */
    fun linkDiscord() = viewModelScope.launch {
        runTask(tr("Готовим привязку Discord")) {
            val url = container.portal.discordLinkUrl()
            if (url.isEmpty()) throw IllegalStateException(tr("сайт не выдал ссылку привязки"))
            state.update { it.copy(linkUrl = url) }
        }
    }

    fun linkTelegram() = viewModelScope.launch {
        runTask(tr("Готовим привязку Telegram")) {
            val url = container.portal.telegramLinkUrl()
            if (url.isEmpty()) throw IllegalStateException(tr("сайт не выдал ссылку привязки"))
            state.update { it.copy(linkUrl = url) }
        }
    }

    fun unlinkDiscord() = viewModelScope.launch {
        runTask(tr("Отвязываем Discord")) {
            container.portal.unlinkDiscord()
            loadAccountDetails()
        }
    }

    fun unlinkTelegram() = viewModelScope.launch {
        runTask(tr("Отвязываем Telegram")) {
            container.portal.unlinkTelegram()
            loadAccountDetails()
        }
    }

    fun revokeOtherSessions() = viewModelScope.launch {
        runTask(tr("Закрываем другие входы")) {
            container.portal.revokeOtherSessions()
            loadAccountDetails()
            notice(tr("Другие входы закрыты"))
        }
    }

    /**
     * The skin, the wardrobe, the capes and the rewards come from four places at
     * once. A single one of them failing must not leave the screen empty, so each
     * is read on its own and what arrived is shown.
     */
    fun loadSkins() = viewModelScope.launch {
        if (!millidaReady()) return@launch
        loadArea(Area.SKINS) { ticket ->
            val profile = attempt { container.wardrobe.profile() }
            val items = attempt { container.wardrobe.wardrobe() }
            val capes = attempt { container.wardrobe.capes() }
            val rewards = attempt { container.wardrobe.rewards() }
            ticket.commit {
                it.copy(
                    gameProfile = profile.getOrDefault(it.gameProfile),
                    wardrobe = items.getOrDefault(it.wardrobe),
                    capes = capes.getOrDefault(it.capes),
                    rewards = rewards.getOrDefault(it.rewards),
                )
            }
            listOf(profile, items, capes, rewards).firstFailure()?.let { throw it }
        }
    }

    fun uploadSkin(bytes: ByteArray, slim: Boolean, name: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Ставим скин")) { applyMillidaSkin(bytes, slim, name) }
        if (done) onDone()
    }

    /** A catalogue or link skin goes through the checked import first, then on like an uploaded file. */
    fun wearSkinUrl(url: String, name: String, slim: Boolean?, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Ставим скин")) {
            val imported = container.skinImport.byUrl(url)
            val arms = slim ?: slimArms(imported.bytes) ?: false
            applyMillidaSkin(imported.bytes, arms, name.ifEmpty { imported.name })
        }
        if (done) onDone()
    }

    private suspend fun applyMillidaSkin(bytes: ByteArray, slim: Boolean, name: String) {
        if (bytes.size > SKIN_LIMIT) {
            throw IllegalStateException(tr("Файл больше 512 КБ — возьми обычный скин 64×64"))
        }
        val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        container.wardrobe.applyTexture("skin", encoded, slim, name)
        notice(tr("Скин применён"))
        loadSkins()
    }

    /** The licence's skin and capes: read and changed at Mojang with the token a launch would use. */
    val licence: LicenceModel by lazy {
        LicenceModel(
            services = container.minecraftServices,
            skinImport = container.skinImport,
            scope = viewModelScope,
            token = { licenceToken() },
            notice = { text, isError -> notice(text, isError) },
        )
    }

    val mojangCapes: MojangCapes by lazy { MojangCapes(container.wardrobe, viewModelScope) }

    /** The try-on bill: the shop takes the rubies, and only what it confirmed becomes owned and goes on. */
    fun buyTryOn(bill: net.millida.launcher.core.rubies.WardrobeBill) {
        shop.buyFromWardrobe(bill.items.map { it.art() }, bill.prices) { codes -> cosmeticWardrobe.wearBought(codes) }
    }

    /** The mod's items, emotes, saved looks and the site's skin showcase, shared by the character screen and the lobby. */
    val cosmeticWardrobe: net.millida.launcher.ui.character.CosmeticsModel by lazy {
        net.millida.launcher.ui.character.CosmeticsModel(
            client = net.millida.launcher.core.cosmetics.CosmeticsClient(container.millidaAuth),
            showcaseClient = net.millida.launcher.core.skins.SkinShowcase(container.millidaAuth),
            outfitStore = net.millida.launcher.core.cosmetics.OutfitStore(java.io.File(getApplication<Application>().filesDir, "outfits")),
            scope = viewModelScope,
            notice = { text, isError -> notice(text, isError) },
        )
    }

    private suspend fun licenceToken(): String {
        val account = state.value.account
        if (account == null || account.kind != AccountKind.MICROSOFT) {
            throw IllegalStateException(tr("Выбери аккаунт Microsoft, чтобы менять скин лицензии"))
        }
        return microsoftSession(account, navigate = false).accessToken
    }

    /** The model is part of the texture for the server, so the same skin is sent again. */
    fun setSkinModel(slim: Boolean) = viewModelScope.launch {
        val current = state.value.gameProfile
        if (current == null || current.skinUrl.isEmpty()) {
            notice(tr("Сначала поставь скин"), isError = true)
            return@launch
        }
        if (current.slim == slim) return@launch
        runTask(if (slim) tr("Ставим тонкие руки") else tr("Ставим классическую модель")) {
            val bytes = container.downloader.bytes(current.skinUrl)
            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            container.wardrobe.applyTexture("skin", encoded, slim, "millida-mobile")
            loadSkins()
        }
    }

    fun applyWardrobeItem(id: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Надеваем")) {
            container.wardrobe.applyWardrobe(id)
            notice(tr("Надето"))
            loadSkins()
        }
        if (done) onDone()
    }

    fun removeWardrobeItem(id: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Убираем из гардероба")) {
            container.wardrobe.removeWardrobe(id)
            loadSkins()
        }
        if (done) onDone()
    }

    fun applyCape(id: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Надеваем плащ")) {
            container.wardrobe.applyCape(id)
            notice(tr("Плащ надет"))
            loadSkins()
        }
        if (done) onDone()
    }

    /** An empty texture is the server's way to take the cape off the Millida profile. */
    fun takeOffCape(onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Снимаем плащ")) {
            container.wardrobe.applyTexture("cape", "", false, "")
            notice(tr("Плащ снят"))
            loadSkins()
        }
        if (done) onDone()
    }

    fun claimReward(code: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        val done = runTask(tr("Забираем награду")) {
            val reward = container.wardrobe.claim(code)
            state.update { current ->
                current.copy(rewards = current.rewards.map { if (it.code == reward.code) reward else it })
            }
            notice(tr("Плащ «{0}» в гардеробе", reward.title.ifEmpty { code }), tone = ToastTone.Info)
            loadSkins()
        }
        if (done) onDone()
    }

    fun refreshHosted() = viewModelScope.launch {
        loadArea(Area.HOSTING) { ticket ->
            if (!millidaReady()) return@loadArea
            val hosted = container.hosting.servers()
            ticket.commit { it.copy(hosted = hosted) }
        }
    }

    /**
     * From the game screen of a vanilla build that drew a black screen: the build takes the
     * version a phone plays well, which is installed on the way, and the game starts again.
     */
    fun switchVersionAndPlay(profileId: String, version: String) = viewModelScope.launch {
        val build = container.profiles.load().firstOrNull { it.id == profileId } ?: return@launch
        // Only a build without a loader: a build with mods and packs stays as its author made it.
        if (build.loader != LoaderKind.VANILLA || build.gameVersion == version) return@launch
        val switched = build.copy(gameVersion = version, versionId = version)
        val profiles = container.profiles.upsert(switched)
        state.update { it.copy(profiles = profiles) }
        // A second game cannot start while the first one's process is still going.
        withTimeoutOrNull(GAME_PROCESS_WAIT_MS) {
            while (GameProcess.alive(getApplication())) delay(200)
        }
        play(switched)
    }

    private suspend fun checkMissingMods(profile: Profile): List<InstallableMod> = try {
        withTimeoutOrNull(MISSING_MODS_CHECK_MS) { installableMissingMods(profile) }.orEmpty()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("millida", "проверка модов перед запуском: ${error.message}")
        emptyList()
    }

    private suspend fun checkModProblems(profile: Profile) = withTimeoutOrNull(MISSING_MODS_CHECK_MS) {
        withContext(Dispatchers.IO) {
            val mods = File(container.profiles.directory(profile), "mods")
            val signature = folderSignature(profile, mods)
            if (PreLaunchCache.cleanFor(prefs.cleanScan(profile.id, "problems"), signature)) {
                return@withContext emptyList()
            }
            val found = ModCompat.problems(mods, profile.gameVersion, profile.loader)
            if (found.isEmpty()) prefs.setCleanScan(profile.id, "problems", signature)
            found
        }
    }.orEmpty()

    /** Mods folder state plus what the scans depend on besides the files: game version and loader. */
    private fun folderSignature(profile: Profile, mods: File): String =
        PreLaunchCache.signature(mods, "${profile.gameVersion}/${profile.loader.id}")

    /**
     * The Millida mod answer: a fresh stored one is used at once and renewed in the background;
     * without one the check runs as before, under its time limit, and its result is stored.
     */
    private suspend fun cachedMillidaModAction(profile: Profile, declined: Boolean): LaunchModAction? {
        val signature = withContext(Dispatchers.IO) {
            try { folderSignature(profile, File(container.profiles.directory(profile), "mods")) } catch (e: Exception) { null }
        }
        if (signature == null) return withTimeoutOrNull(MOD_OFFER_CHECK_MS) { millidaModAction(profile, declined) }
        val stored = PreLaunchCache.decodeOffer(prefs.modOffer(profile.id))
        val remember: (LaunchModAction) -> Unit = { action ->
            prefs.setModOffer(
                profile.id,
                PreLaunchCache.encodeOffer(
                    PreLaunchCache.Offer(PreLaunchCache.LaunchActionName.valueOf(action.name), signature, declined, System.currentTimeMillis()),
                ),
            )
        }
        if (PreLaunchCache.offerUsable(stored, signature, declined, System.currentTimeMillis())) {
            viewModelScope.launch {
                try {
                    withTimeoutOrNull(MOD_OFFER_REFRESH_MS) { millidaModAction(profile, declined) }?.let(remember)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("millida", "обновление ответа по моду Millida: ${error.message}")
                }
            }
            return LaunchModAction.valueOf(stored!!.action.name)
        }
        val quick = withTimeoutOrNull(MOD_OFFER_CHECK_MS) { millidaModAction(profile, declined) }
        if (quick != null) return quick.also(remember)
        // Slow line (3 s timeout on a Redmi every start, 08.11.2026): finish the check in the background
        // so the next start takes the stored answer instead of waiting again.
        viewModelScope.launch {
            try {
                withTimeoutOrNull(MOD_OFFER_REFRESH_MS) { millidaModAction(profile, declined) }?.let(remember)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("millida", "ответ по моду Millida в фоне: ${error.message}")
            }
        }
        return null
    }

    /** Shows the launch progress the moment «Играть» is tapped, so the pre-launch reads do not look like a dead button. */
    private fun checksBegin() {
        val label = tr("Проверяем моды")
        if (BuildConfig.TEST_HOOKS) Log.i("millida-test", "STAGE checks start")
        state.update { it.copy(tasks = it.tasks + label, preparingGame = true) }
    }

    /** Idempotent: only the call that finds the label removes it and drops the flag. */
    private fun checksEnd() {
        val label = tr("Проверяем моды")
        state.update { current ->
            val at = current.tasks.lastIndexOf(label)
            if (at < 0) {
                current
            } else {
                val remaining = current.tasks.toMutableList().also { it.removeAt(at) }
                if (BuildConfig.TEST_HOOKS) Log.i("millida-test", "STAGE checks end")
                current.copy(
                    tasks = remaining,
                    preparingGame = false,
                    progress = if (remaining.isEmpty()) 0f else current.progress,
                )
            }
        }
    }

    fun play(
        profile: Profile,
        serverAddress: String = "",
        memoryConfirmed: Boolean = false,
        modAnswered: Boolean = false,
        modsChecked: Boolean = false,
        networkChecked: Boolean = false,
    ) {
        if (playJob?.isActive == true) {
            notice(tr("Игра уже готовится"), isError = true)
            return
        }
        if (heldStart.value != null) dropHeldStart()
        val session = state.value.account
        if (session == null) {
            state.update { it.copy(loginGate = true) }
            return
        }
        if (!memoryConfirmed && prefs.liteMode == null) {
            val mods = File(container.profiles.directory(profile), "mods")
                .listFiles { file -> file.extension == "jar" }?.size ?: 0
            if (MemoryTuning.liteOffer(container.deviceMemory(), mods)) {
                state.update { it.copy(liteOffer = PendingLite(profile, serverAddress)) }
                return
            }
        }
        if (!memoryConfirmed) {
            val low = MemoryTuning.lowMemory(container.deviceMemory())
            if (low != null) {
                state.update { it.copy(lowMemoryPlay = PendingPlay(profile, serverAddress, low)) }
                return
            }
        }
        if (!modAnswered || !modsChecked) {
            val checking = viewModelScope.launch(start = CoroutineStart.LAZY) {
                checksBegin()
                try {
                    // The three reads are independent, so they run side by side; the
                    // answers are still taken in the old order: offer, missing, problems.
                    val missingJob = async { checkMissingMods(profile) }
                    val problemsJob = async { checkModProblems(profile) }
                    if (!modAnswered) {
                        val declined = profile.id in prefs.millidaModDeclined
                        val action = try {
                            cachedMillidaModAction(profile, declined)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w("millida", "проверка мода Millida перед запуском: ${error.message}")
                            null
                        }
                        when (action) {
                            LaunchModAction.OFFER -> {
                                missingJob.cancel(); problemsJob.cancel()
                                checksEnd()
                                playJob = null
                                state.update { it.copy(millidaModOffer = PendingModOffer(profile, serverAddress)) }
                                return@launch
                            }
                            LaunchModAction.UPDATE -> {
                                missingJob.cancel(); problemsJob.cancel()
                                checksEnd()
                                playJob = null
                                updateMillidaModAndPlay(profile, serverAddress)
                                return@launch
                            }
                            LaunchModAction.NONE, null -> Unit
                        }
                    }
                    val missing = missingJob.await()
                    if (missing.isNotEmpty()) {
                        problemsJob.cancel()
                        checksEnd()
                        installMissingMods(PendingMissingMods(profile, serverAddress, missing))
                        return@launch
                    }
                    val problems = problemsJob.await()
                    checksEnd()
                    playJob = null
                    if (problems.isEmpty()) {
                        play(profile, serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true)
                    } else {
                        state.update { it.copy(modProblems = PendingModProblems(profile, serverAddress, problems)) }
                    }
                } finally {
                    checksEnd()
                }
            }
            playJob = checking
            checking.start()
            return
        }
        if (!networkChecked) {
            val measuring = viewModelScope.launch(start = CoroutineStart.LAZY) {
                checksBegin()
                val bytes = try { if (meteredNetwork()) {
                    try {
                        withTimeoutOrNull(DOWNLOAD_ESTIMATE_MS) { withContext(Dispatchers.IO) { downloadEstimate(profile) } } ?: 0L
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w("millida", "оценка загрузки перед запуском: ${error.message}")
                        0L
                    }
                } else {
                    0L
                } } finally { checksEnd() }
                playJob = null
                if (CellularDownload.needsConsent(bytes)) {
                    state.update { it.copy(cellularPlay = PendingCellular(profile, serverAddress, bytes)) }
                } else {
                    play(profile, serverAddress, memoryConfirmed = true, modAnswered = true, modsChecked = true, networkChecked = true)
                }
            }
            playJob = measuring
            measuring.start()
            return
        }
        wifiWait?.let { stopWaitingForWifi() }

        val keepAlive = keepAliveWhilePreparing()
        playJob = viewModelScope.launch {
            runTask(tr("Готовим игру")) {
                var launchStage = "prepare"
                try {
                    state.update { it.copy(preparingGame = true) }
                    launchStage = "session"
                    val resolvedSession = gameSession(joiningServer = serverAddress.isNotBlank())
                        ?: throw IllegalStateException(tr("сессия не получена — войди в аккаунт заново"))

                    launchStage = "pack"
                    val admission = admitPack(profile) ?: return@runTask
                    val build = if (withContext(Dispatchers.IO) { container.packs.ownLaunchLost(profile) }) {
                        launchStage = "repair"
                        state.update { it.copy(progressNote = tr("Сборка распакована не полностью — ставим её заново"), progress = 0f) }
                        withContext(Dispatchers.IO) {
                            container.packs.update(profile, onProgress = { step -> publishPack(step) })
                        }.also { reloadProfiles() }
                    } else {
                        profile
                    }
                    val packLaunch = PackLaunches.trusted(container.profiles.directory(build))
                    if (packLaunch == null && PackLaunches.unusable(container.profiles.directory(build))) {
                        throw IllegalStateException(
                            tr("у «{name}» свой запуск, но лаунчер не смог его прочитать — переустанови сборку из каталога, а если не поможет, напиши в поддержку", build.name),
                        )
                    }
                    launchStage = "install"
                    val version = installWithLoader(build)
                    val javaMajor = packLaunch?.javaMajor ?: version.javaMajor
                    VideoSettings.applySafeDefaults(
                        gameDir = container.profiles.directory(build),
                        force = prefs.safeGraphics,
                        frameCap = if (prefs.highRefresh) FrameCap.forDisplay(displayRefreshRates()) else null,
                    )
                    VideoSettings.setOptions(container.profiles.directory(build), mapOf("autoJump" to prefs.autoJump.toString()))
                    val totalMb = container.deviceMemory().totalMb
                    if (prefs.liteMode ?: MemoryTuning.liteByDefault(totalMb)) {
                        VideoSettings.applyLite(container.profiles.directory(build), MemoryTuning.liteDistance(totalMb))
                    }
                    VideoSettings.setLanguageIfUnset(container.profiles.directory(build), net.millida.launcher.core.i18n.I18n.code)
                    val blocked = PhoneBlockedMods.disableIn(File(container.profiles.directory(build), "mods"))
                    if (blocked.isNotEmpty()) notice(tr("Отключены моды, которые на телефоне не работают. {0}", blocked.joinToString("; ")))

                    launchStage = "memory"
                    val memory = container.deviceMemory()
                    val modCount = File(container.profiles.directory(build), "mods")
                        .listFiles { file -> file.extension == "jar" }?.size ?: 0
                    val plan = MemoryTuning.plan(memory, build.loader, modCount, packLaunch?.minRamMb ?: 0)
                    plan.warning?.let { notice(it, isError = true) }
                    if (!plan.canLaunch) {
                        throw IllegalStateException(
                            plan.warning ?: tr("не хватает свободной памяти для запуска"),
                        )
                    }

                    launchStage = "runtime"
                    state.update { it.copy(progressNote = tr("Ставим виртуальную машину Java и рендерер"), progress = RUNTIME_STAGE_PROGRESS) }
                    val runtime = RuntimeImport.installed(container.layout, javaMajor)
                        ?: container.runtimeInstaller().install(
                        javaMajor = javaMajor,
                        abi = container.runner.abi,
                        rendererId = build.rendererId.ifEmpty { state.value.rendererId }.ifEmpty { null },
                    ) { transfer ->
                        state.update {
                            it.copy(
                                progress = if (transfer.totalBytes > 0) {
                                    transfer.doneBytes.toFloat() / transfer.totalBytes
                                } else {
                                    0f
                                },
                                progressNote = tr("Рантайм: {current}", transfer.current),
                            )
                        }
                    }

                    val latest = state.value.profiles.firstOrNull { it.id == build.id } ?: build
                    val heap = when {
                        latest.memoryMb > 0 -> latest.memoryMb.coerceAtLeast(PROFILE_HEAP_FLOOR_MB)
                        state.value.memoryOverrideMb > 0 -> state.value.memoryOverrideMb
                        else -> plan.heapMb
                    }

                    // The game runs in its own process: the desktop virtual machine
                    // replaces signal handlers the Android runtime depends on, and in
                    // the launcher process that killed the system drawing threads.
                    // Everything the game needs is prepared here; the arguments are
                    // assembled on the other side, in that process.
                    launchStage = "start"
                    if (!appResumed.value) {
                        holdStart(build, serverAddress)
                        return@runTask
                    }
                    val size = screenSize()
                    val intent = GameActivity.intent(
                        context = getApplication(),
                        profileId = build.id,
                        session = resolvedSession,
                        heapMb = heap,
                        windowWidth = size.first,
                        windowHeight = size.second,
                        serverAddress = serverAddress,
                        packJvmArgs = admission.tokenArgs,
                    )
                    stampPlayed(build.id)
                    getApplication<Application>().startActivity(intent)
                    if (BuildConfig.TEST_HOOKS) packTest?.let { Log.i("millida-test", "PACKTEST $it launched") }
                    state.update { it.copy(progressNote = "") }
                    if (admission.watch) watchPackAccess(build, admission.slug)
                } catch (error: Exception) {
                    if (BuildConfig.TEST_HOOKS) packTest?.let { Log.i("millida-test", "PACKTEST $it launch-fail $launchStage ${error.message?.take(160)}") }
                    container.telemetry.gameLaunchFailed(launchFacts(profile), launchStage, error, null)
                    throw error
                }
            }
        }
        val started = playJob
        started?.invokeOnCompletion {
            if (playJob === started) state.update { it.copy(preparingGame = false) }
            keepAlive.cancel()
        }
    }

    /** A build that is already in place starts before the delay runs out and never raises the service. */
    private var keepAliveHolders = 0

    /** Game preparation and a build install may overlap: the service stays up until the last of them lets go. */
    private fun keepAliveWhilePreparing(): Job = viewModelScope.launch {
        delay(DOWNLOAD_NOTICE_DELAY_MS)
        val app = getApplication<Application>()
        if (keepAliveHolders++ == 0) GameInstallService.start(app)
        try {
            awaitCancellation()
        } finally {
            if (--keepAliveHolders == 0) GameInstallService.stop(app)
        }
    }

    /**
     * Our API's word on a catalogue build before it starts. Null when the start
     * is called off and a window explains why: the key window for a closed
     * pack, or the forfeit notice for a pack whose access is gone.
     */
    /** What the launcher knows about a start before the game process takes over. */
    private fun launchFacts(profile: Profile): LaunchFacts {
        val origin = runCatching { PackOriginStore.read(container.profiles.directory(profile)) }.getOrNull()
        val (pack, modpack) = LaunchFacts.origin(origin?.source, origin?.id)
        return LaunchFacts(
            build = TelemetryPrivacy.buildTag(profile.name, pack) ?: "default",
            mc = profile.gameVersion,
            loader = profile.loader.id,
            pack = pack,
            modpack = modpack,
            renderer = profile.rendererId.ifEmpty { state.value.rendererId }.ifEmpty { null },
        )
    }

    /** The cached list applies at once; the server is asked at most once an hour, and a failure keeps the cache. */
    private fun refreshPhoneBlocked() {
        val cached = prefs.phoneBlocked
        cached?.let { PhoneBlocked.set(it.ids) }
        PhoneBlocked.setStats(prefs.phonePackStats)
        viewModelScope.launch(Dispatchers.IO) {
            val fresh = PhoneBlocked.refresh(cached, System.currentTimeMillis()) { HubClient(container.millidaAuth).phoneBlocked() }
            if (fresh != null && fresh !== cached) {
                prefs.phoneBlocked = fresh
                prefs.phonePackStats = PhoneBlocked.allStats()
                PhoneBlocked.set(fresh.ids)
            }
        }
    }

    private suspend fun admitPack(profile: Profile): PackAdmission? = try {
        packGate.admit(container.profiles.directory(profile))
    } catch (lost: PackAccessLost) {
        notice(forfeitPack(profile, lost.slug, lost.message.orEmpty()), isError = true)
        null
    } catch (denied: PackAccessDenied) {
        val slug = PackOriginStore.read(container.profiles.directory(profile))?.id.orEmpty()
        withContext(Dispatchers.Main) {
            millidaShelf.openKey(slug, profile.name, denied.message.orEmpty())
        }
        null
    }

    /** Runs beside the game for as long as its process lives; the launcher process outlasts it. */
    private fun watchPackAccess(profile: Profile, slug: String) {
        packWatch?.cancel()
        val app = getApplication<Application>()
        packWatch = viewModelScope.launch {
            val reason = PackAccessWatch.watch(
                slug = slug,
                running = { GameProcess.alive(app) },
                check = { withContext(Dispatchers.IO) { container.packApi.access(it) } },
            ) ?: return@launch
            notice(forfeitPack(profile, slug, reason), isError = true)
        }
    }

    fun cancelPlay() {
        val job = playJob?.takeIf { it.isActive } ?: return
        job.cancel()
        viewModelScope.launch {
            job.join()
            notice(tr("Запуск отменён"), tone = ToastTone.Info)
        }
    }

    /** [inline] keeps the code on the sign-in screen that asked for it, as the desktop's Login does, instead of the dialog. */
    fun loginMillida(inline: Boolean = false) {
        runMillidaLogin {
            val auth = container.millidaAuth
            auth.pendingLogin()?.takeIf { it.approved } ?: auth.startLogin(inline)
        }
    }

    /** Carries on the sign-in a previous process left unfinished; its page is already open in the browser. */
    private fun resumeMillidaLogin(pending: PendingLogin) {
        if (loginJob?.isActive == true) return
        openedLoginCode = pending.userCode
        runMillidaLogin { pending }
    }

    /** True once per Millida code, so coming back to the screen does not throw the player into the browser again. */
    fun claimLoginPage(prompt: LoginPrompt): Boolean {
        if (prompt.kind != AccountKind.MILLIDA) return true
        if (prompt.code == openedLoginCode) return false
        openedLoginCode = prompt.code
        return true
    }

    private fun runMillidaLogin(obtain: suspend () -> PendingLogin) {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            runTask(MILLIDA_LOGIN_TASK) {
                try {
                    val pending = obtain()
                    if (!pending.approved) {
                        state.update {
                            it.copy(loginPrompt = LoginPrompt(pending.userCode, pending.verifyUrl, AccountKind.MILLIDA, pending.inline))
                        }
                    }
                    completeMillidaLogin(pending)
                } catch (failed: IOException) {
                    val retryAtMs = (failed as? RateLimited)?.retryAfterSeconds?.let { System.currentTimeMillis() + it * 1000L }
                    state.update { it.copy(loginPrompt = null, loginRetryAtMs = retryAtMs ?: it.loginRetryAtMs) }
                    throw IOException(FriendsErrors.text(failed, tr("Вход не выполнен")), failed)
                }
            }
        }
    }

    private suspend fun completeMillidaLogin(pending: PendingLogin) {
        val auth = container.millidaAuth
        val watch = LoginWaitWatch()
        val approved = auth.awaitApproval(pending) { failure ->
            if (watch.shouldTell(failure, visible = appResumed.value)) {
                notice(FriendsErrors.text(failure, tr("Нет связи с Millida — проверь интернет и повтори")), isError = true)
            }
        }
        if (!approved) {
            state.update { it.copy(loginPrompt = null) }
            notice(tr("Код входа истёк — попробуй снова"), isError = true)
            return
        }
        state.update { it.copy(millidaSignedIn = true) }
        val session = auth.awaitGameSession()
        val returning = prefs.millidaEver
        prefs.millidaEver = true
        saveAccount(AccountKind.MILLIDA, session)
        auth.finishLogin()
        val stepDue = FirstRunGameStep.due(
            returning = returning,
            state = prefs.firstRun,
            hasGame = state.value.accounts.any { FirstRunGameStep.isGameAccount(it.kind) },
        )
        if (stepDue) prefs.firstRun = FirstRunGameStep.PENDING
        state.update {
            it.copy(
                loginPrompt = null,
                sessionExpired = it.sessionExpired.takeUnless { kind -> kind == AccountKind.MILLIDA },
                gameStep = stepDue,
                loginGate = false,
                guestAllowed = LoginGate.guestAllowed(prefs.millidaEver),
            )
        }
        notice(tr("Вход выполнен: {nick}", session.nick))
        refreshPortal()
    }

    /** [inline] keeps the code in the panel that asked for it, as the desktop's account window does, instead of the dialog. */
    fun loginMicrosoft(inline: Boolean = false) {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            runTask(MICROSOFT_LOGIN_TASK) {
                val prompt = container.microsoftAuth.startDeviceFlow()
                state.update {
                    it.copy(loginPrompt = LoginPrompt(prompt.userCode, prompt.verificationUri, AccountKind.MICROSOFT, inline))
                }
                val deadline = System.currentTimeMillis() + prompt.expiresInSec * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(prompt.intervalSec.coerceAtLeast(3) * 1000L)
                    when (val poll = container.microsoftAuth.poll(prompt.deviceCode)) {
                        DevicePoll.Pending -> Unit
                        is DevicePoll.Ready -> {
                            val account = saveAccount(AccountKind.MICROSOFT, poll.session)
                            storeMicrosoftTokens(account, poll)
                            state.update {
                                it.copy(
                                    loginPrompt = null,
                                    sessionExpired = it.sessionExpired.takeUnless { kind -> kind == AccountKind.MICROSOFT },
                                )
                            }
                            notice(tr("Вошли как {nick}", poll.session.nick))
                            return@runTask
                        }
                    }
                }
                state.update { it.copy(loginPrompt = null) }
                notice(tr("Код Microsoft истёк — попробуй снова"), isError = true)
            }
        }
    }

    fun signIn(kind: AccountKind) {
        when (kind) {
            AccountKind.MICROSOFT -> loginMicrosoft()
            AccountKind.MILLIDA, AccountKind.OFFLINE -> loginMillida()
        }
    }

    /** Returns whether the nick was taken, so the panel that asked closes only on success. */
    fun addOffline(typed: String): Boolean {
        if (!BuildConfig.OFFLINE_LOGIN || !BuildConfig.GUEST_LOGIN) return false
        val nick = typed.trim()

        if (!OfflineAuth.validNick(nick)) {
            notice(tr("Ник: латиница, цифры и _, от 3 до 16 символов"), isError = true)
            return false
        }
        viewModelScope.launch {
            runTask(tr("Сохраняем аккаунт")) {
                saveAccount(AccountKind.OFFLINE, OfflineAuth.session(nick))
                notice(tr("Аккаунт создан: {nick}", nick))
            }
        }
        return true
    }

    /** Debug builds only: `adb shell am start ... --es debugNick Tester` lets a test phone into the lobby without a Millida account. */
    fun debugSignInOffline(nick: String) {
        if (!BuildConfig.TEST_HOOKS || !OfflineAuth.validNick(nick)) return
        finishOnboarding()
        viewModelScope.launch {
            saveAccount(AccountKind.OFFLINE, OfflineAuth.session(nick))
            state.update { it.copy(loginGate = false, gameStep = false) }
        }
    }

    private var packTest: String? = null

    /**
     * Debug builds only (DebugPackTestReceiver): installs a catalogue pack and starts it, one line per step in
     * logcat tag `millida-test`. [pack] is a Millida slug, `modrinth:<slug>` or `curseforge:<id>`.
     */
    fun debugPackTest(pack: String, nick: String) {
        if (!BuildConfig.TEST_HOOKS) return
        val say = { text: String -> Log.i("millida-test", "PACKTEST $pack $text"); Unit }
        // A blank nick keeps the account already signed in (a Millida account opens the catalogue).
        if (nick.isNotBlank() && !OfflineAuth.validNick(nick)) return say("install-fail bad nick")
        if (nick.isNotBlank() && state.value.account?.nick != nick) {
            finishOnboarding()
            saveAccount(AccountKind.OFFLINE, OfflineAuth.session(nick))
            state.update { it.copy(loginGate = false, gameStep = false) }
        }
        packTest = pack
        val failed = { error: Throwable -> say("install-fail ${error.javaClass.simpleName}: ${error.message?.take(160)?.replace('\n', ' ')}"); true }
        val installed = { build: Profile ->
            say("install-ok ${build.id} ${build.gameVersion} ${build.loader.id}")
            state.update { it.copy(activeProfileId = build.id) }
            play(build, memoryConfirmed = true, modAnswered = true, modsChecked = true, networkChecked = true)
        }
        val source = pack.substringBefore(':', "").lowercase()
        val id = pack.substringAfter(':')
        if (source == "version") {
            // `version:<mc>[:fabric]` — a plain build of that version, to time a bare start.
            val mc = id.substringBefore(':')
            val loader = LoaderKind.entries.firstOrNull { it.id == id.substringAfter(':', "vanilla") } ?: LoaderKind.VANILLA
            viewModelScope.launch {
                runCatching {
                    val name = "test-$mc-${loader.id}"
                    container.profiles.load().firstOrNull { it.name == name } ?: run {
                        createProfileNow(name, mc, loader)
                        container.profiles.load().first { it.name == name }
                    }
                }.onSuccess { installed(it) }.onFailure { failed(it) }
            }
            return
        }
        if (source == "modrinth" || source == "curseforge") {
            val cf = source == "curseforge"
            catalogModel.installModpack(
                CatalogItem(projectId = id, slug = id, title = id, source = if (cf) CatalogSource.CURSEFORGE else CatalogSource.MODRINTH),
                onFailure = failed,
                onInstalled = installed,
            )
        } else {
            // A pack already on the phone starts as a player's second tap would, so repeat runs time a warm start.
            viewModelScope.launch {
                container.packs.installedCatalogPack(container.profiles.load(), pack)?.let {
                    say("install-ok warm")
                    return@launch installed(it)
                }
                val started = catalogModel.runModpack(MillidaShelfModel.key(pack), pack, failed, installed) { onStep ->
                    container.packs.installCatalogPack(pack, null, onStep)
                }
                if (!started) say("install-fail busy")
            }
        }
    }

    /**
     * The desktop's tap on a licence that lost its sign-in: the stored one is tried
     * again first, and only a refusal sends the player through Microsoft anew.
     */
    fun recheckLicence(account: Account) {
        selectAccount(account)
        notice(tr("Проверяем лицензию Microsoft…"), tone = ToastTone.Info)
        viewModelScope.launch {
            val alive = try {
                withContext(Dispatchers.IO) { microsoftSession(account, navigate = false) }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                false
            }
            if (alive) {
                state.update { it.copy(sessionExpired = it.sessionExpired.takeUnless { kind -> kind == AccountKind.MICROSOFT }) }
                notice(tr("Активный аккаунт: {nick}", account.nick))
            } else {
                notice(tr("Вход по лицензии слетел — подтверди аккаунт Microsoft заново"), isError = true)
                loginMicrosoft()
            }
        }
    }

    /** The desktop's quickStart: a returning player plays under a fresh offline «PlayerNNNN» without signing in again. */
    fun playAsGuest() {
        if (!LoginGate.guestAllowed(prefs.millidaEver)) {
            notice(tr("Сначала войди в аккаунт Millida — это нужно один раз"), isError = true)
            return
        }
        viewModelScope.launch {
            runTask(tr("Сохраняем аккаунт")) {
                val session = OfflineAuth.session(LoginGate.guestNick())
                saveAccount(AccountKind.OFFLINE, session)
                state.update { it.copy(loginGate = false) }
                notice(tr("Вошли как {nick}", session.nick))
            }
        }
    }

    fun selectAccount(account: Account) {
        prefs.activeAccountId = account.id
        state.update { it.copy(account = account) }
        if (account.kind == AccountKind.MILLIDA) viewModelScope.launch { refreshPortal() }
    }

    fun removeAccount(account: Account) = viewModelScope.launch(Dispatchers.IO) {
        guarded {
        val remaining = container.accounts.remove(account.id)
        container.vault.remove(msRefreshKey(account))
        container.vault.remove(msTokenKey(account))
        container.vault.remove(msExpiresKey(account))
        val millida = account.kind == AccountKind.MILLIDA
        if (millida) container.millidaAuth.signOut()
        val active = remaining.firstOrNull()
        prefs.activeAccountId = active?.id.orEmpty()
        state.update {
            val kept = if (millida) clearMillidaData(it).copy(millidaSignedIn = false) else it
            kept.copy(accounts = remaining, account = active, loginGate = LoginGate.afterRemoval(remaining))
        }
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        loginJob = null
        container.millidaAuth.finishLogin()
        state.update { it.copy(loginPrompt = null) }
    }

    /** Throws with a message for the player when the account has to sign in again. */
    private suspend fun gameSession(joiningServer: Boolean = false): GameSession? {
        val account = state.value.account ?: return null
        // The store build plays on a Minecraft licence only.
        if (!BuildConfig.OFFLINE_LOGIN && account.kind != AccountKind.MICROSOFT) {
            throw IllegalStateException(tr("В этой версии игра запускается только с лицензией Minecraft — войди через Microsoft"))
        }
        return when (account.kind) {
            AccountKind.OFFLINE -> if (carriesMillida(account)) millidaOrOffline(account) else OfflineAuth.session(account.nick)
            AccountKind.MILLIDA -> try {
                container.millidaAuth.gameSession()
            } catch (error: IOException) {
                // Single-player and local worlds do not need our session: an expired sign-in or an
                // unreachable api.millida.net must not block the launch. Joining a server still does.
                if (!joiningServer && account.nick.isNotBlank()) {
                    notice(tr("Вход Millida недоступен — играем офлайн"))
                    return OfflineAuth.session(account.nick)
                }
                if (error is Unauthorized) throw signInAgain(AccountKind.MILLIDA)
                throw error
            }

            AccountKind.MICROSOFT -> microsoftSession(account)
        }
    }

    /**
     * An offline nick that is exactly the Millida profile name plays on the Millida
     * session (desktop launchAuthKind): the name is held by that account on the server,
     * so servers with Millida sign-in let it in. Any other nick stays plain offline.
     */
    private fun carriesMillida(account: Account): Boolean {
        val current = state.value
        return current.millidaSignedIn && current.accounts.any { it.kind == AccountKind.MILLIDA && it.nick == account.nick }
    }

    // An offline account never asks to sign in again: without the Millida session it still plays offline.
    private suspend fun millidaOrOffline(account: Account): GameSession = try {
        container.millidaAuth.gameSession().takeIf { it.nick == account.nick } ?: OfflineAuth.session(account.nick)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        OfflineAuth.session(account.nick)
    }

    /**
     * The stored game token lives about a day. It is used while its time is not
     * up and Minecraft still accepts it; otherwise it is renewed first, so a
     * licensed server never meets a dead token.
     */
    private suspend fun microsoftSession(account: Account, navigate: Boolean = true): GameSession {
        val stored = container.vault.read(msTokenKey(account))
        var rejected = false
        if (!stored.isNullOrEmpty() && !microsoftTokenDue(account)) {
            if (container.microsoftAuth.tokenAccepted(stored) != false) {
                return GameSession(account.nick, account.uuid, stored, account.xuid)
            }
            rejected = true
        }
        return refreshMicrosoft(account, spent = stored, rejected = rejected, navigate = navigate)
    }

    /**
     * Serialised and re-read under the lock: a refresh token spent twice is
     * treated by Microsoft as reuse, and the second launch would be refused.
     */
    private suspend fun refreshMicrosoft(
        account: Account,
        spent: String?,
        rejected: Boolean,
        navigate: Boolean = true,
    ): GameSession =
        microsoftRefreshLock.withLock {
            val current = container.vault.read(msTokenKey(account))
            if (!current.isNullOrEmpty() && current != spent && !microsoftTokenDue(account)) {
                return@withLock GameSession(account.nick, account.uuid, current, account.xuid)
            }
            val refreshToken = container.vault.read(msRefreshKey(account))
            if (refreshToken.isNullOrEmpty()) throw signInAgain(AccountKind.MICROSOFT, navigate)
            val ready = try {
                container.microsoftAuth.refresh(refreshToken)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: MicrosoftSignInRequired) {
                throw signInAgain(AccountKind.MICROSOFT, navigate)
            } catch (error: IOException) {
                if (error.isOffline()) {
                    if (current.isNullOrEmpty()) throw IllegalStateException(OFFLINE_TEXT)
                    // Without a network only a single-player world opens, and that
                    // needs no fresh token.
                    notice(tr("Нет сети — вход Microsoft не обновился, по сети играть не выйдет"), isError = true)
                    return@withLock GameSession(account.nick, account.uuid, current, account.xuid)
                }
                val alive = current?.takeIf { it.isNotEmpty() && !rejected && microsoftTokenAlive(account) }
                    ?: throw IllegalStateException(
                        error.message?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Microsoft не ответил — повтори запуск через минуту"),
                    )
                notice(tr("Вход Microsoft не обновился — играем со старым, он ещё действует"), tone = ToastTone.Info)
                return@withLock GameSession(account.nick, account.uuid, alive, account.xuid)
            }
            storeMicrosoftTokens(account, ready)
            ready.session
        }

    private fun storeMicrosoftTokens(account: Account, ready: DevicePoll.Ready) {
        container.vault.write(msTokenKey(account), ready.session.accessToken)
        container.vault.write(msRefreshKey(account), ready.refreshToken)
        container.vault.write(
            msExpiresKey(account),
            (System.currentTimeMillis() + ready.expiresInSec * 1000L).toString(),
        )
    }

    private fun microsoftTokenDue(account: Account): Boolean {
        val expiresAt = container.vault.read(msExpiresKey(account))?.toLongOrNull() ?: return false
        return System.currentTimeMillis() >= expiresAt - MS_REFRESH_MARGIN_MS
    }

    private fun microsoftTokenAlive(account: Account): Boolean {
        val expiresAt = container.vault.read(msExpiresKey(account))?.toLongOrNull() ?: return false
        return System.currentTimeMillis() < expiresAt
    }

    private suspend fun signInAgain(kind: AccountKind, navigate: Boolean = true): IllegalStateException {
        if (kind == AccountKind.MILLIDA) millidaReady()
        state.update { it.copy(sessionExpired = kind) }
        if (navigate && !state.value.loginGate) withContext(Dispatchers.Main) { open(Screen.ACCOUNT) }
        return IllegalStateException(tr("Вход {0} истёк — войди заново", signInService(kind)))
    }

    private fun saveAccount(kind: AccountKind, session: GameSession): Account {
        val account = Account(
            id = "${kind.name.lowercase()}:${session.nick.lowercase()}",
            kind = kind,
            nick = session.nick,
            uuid = session.uuid,
            xuid = session.xuid,
            addedAt = System.currentTimeMillis(),
        )
        val accounts = container.accounts.upsert(account)
        prefs.activeAccountId = account.id
        val stepDone = FirstRunGameStep.isGameAccount(kind) && prefs.firstRun == FirstRunGameStep.PENDING
        if (stepDone) prefs.firstRun = FirstRunGameStep.DONE
        state.update { it.copy(accounts = accounts, account = account, gameStep = it.gameStep && !stepDone) }
        return account
    }

    private fun msRefreshKey(account: Account) = "${account.id}:ms-refresh"

    private fun msTokenKey(account: Account) = "${account.id}:ms-token"

    private fun msExpiresKey(account: Account) = "${account.id}:ms-expires"

    private fun screenSize(): Pair<Int, Int> {
        val context = getApplication<Application>()
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        manager.defaultDisplay.getRealMetrics(metrics)
        val width = maxOf(metrics.widthPixels, metrics.heightPixels)
        val height = minOf(metrics.widthPixels, metrics.heightPixels)
        val screen = (if (width > 0) width else 1280) to (if (height > 0) height else 720)
        return GameResolution.window(screen.first, screen.second, prefs.resolutionPercent)
    }

    /** Every rate the display can switch to; the game window asks for the fastest one when allowed. */
    private fun displayRefreshRates(): List<Float> {
        val manager = getApplication<Application>().getSystemService(android.hardware.display.DisplayManager::class.java)
        val display = manager?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return emptyList()
        return display.supportedModes.map { it.refreshRate }
    }

    fun setResolutionPercent(percent: Int) {
        prefs.resolutionPercent = percent
        state.update { it.copy(resolutionPercent = prefs.resolutionPercent) }
    }

    fun gamepadMap(): GamepadMap = prefs.gamepadMap

    fun saveGamepadMap(map: GamepadMap) {
        prefs.gamepadMap = map
    }

    fun setHighRefresh(enabled: Boolean) {
        prefs.highRefresh = enabled
        state.update { it.copy(highRefresh = enabled) }
    }

    /** A pack reports its own steps; they reach the player the same way. */
    private fun publishPack(step: PackProgress) {
        state.update {
            it.copy(
                progressNote = listOf(step.stage, step.file).filter { part -> part.isNotEmpty() }.joinToString(": "),
                progress = if (step.total > 0) step.done.toFloat() / step.total else 0f,
            )
        }
    }

    private fun publishLoader(loader: LoaderKind, step: ForgeInstallStep) {
        val (note, fraction) = when (step) {
            ForgeInstallStep.Installer -> tr("{label}: скачиваем установщик", loader.label) to 0f
            is ForgeInstallStep.Libraries ->
                tr("{label}: библиотеки {done} из {total}", loader.label, step.done, step.total) to fractionOf(step.done, step.total)
            ForgeInstallStep.Client -> tr("{label}: клиент игры", loader.label) to 0f
            is ForgeInstallStep.Processors ->
                tr("{label}: собираем клиент, шаг {0} из {total}", loader.label, minOf(step.done + 1, step.total), step.total) to
                    fractionOf(step.done, step.total)
        }
        state.update { it.copy(progressNote = note, progress = fraction) }
    }

    private fun fractionOf(done: Int, total: Int): Float =
        if (total > 0) done.toFloat() / total else 0f

    private fun publish(stage: InstallStage) {
        when (stage) {
            is InstallStage.Meta -> state.update {
                it.copy(progressNote = tr("Читаем описание версии {versionId}", stage.versionId), progress = 0f)
            }

            is InstallStage.Client -> state.update {
                it.copy(
                    progressNote = tr("Клиент игры"),
                    progress = ratio(stage.progress.doneBytes, stage.progress.totalBytes),
                )
            }

            is InstallStage.Libraries -> state.update {
                it.copy(
                    progressNote = tr("Библиотеки: {doneFiles} из {totalFiles}", stage.progress.doneFiles, stage.progress.totalFiles),
                    progress = ratio(stage.progress.doneFiles.toLong(), stage.progress.totalFiles.toLong()),
                )
            }

            is InstallStage.Assets -> state.update {
                it.copy(
                    progressNote = tr("Ресурсы: {doneFiles} из {totalFiles}", stage.progress.doneFiles, stage.progress.totalFiles),
                    progress = ratio(stage.progress.doneFiles.toLong(), stage.progress.totalFiles.toLong()),
                )
            }

            InstallStage.Done -> state.update { it.copy(progressNote = tr("Файлы игры готовы"), progress = 1f) }
        }
    }

    private fun ratio(done: Long, total: Long): Float =
        if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

    /** Nothing on a background thread may throw into the void: an uncaught
     * failure in a coroutine kills the process. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            notice(error.message ?: tr("не получилось"), isError = true)
        }
    }

    /** The phone's cleaner closed the game in the background: say once how to stop it. */
    private fun adviseBatterySettings() {
        if (prefs.cleanerHintShown) return
        prefs.cleanerHintShown = true
        notice(tr("Телефон закрыл игру в фоне. Разреши Millida работу без ограничений в настройках батареи"), tone = ToastTone.Info)
    }

    internal fun notice(
        text: String,
        isError: Boolean = false,
        tone: ToastTone = if (isError) ToastTone.Error else ToastTone.Success,
    ) {
        messageSeq += 1
        val message = Message(messageSeq, text, isError, tone)
        state.update { it.copy(messages = it.messages + message) }
    }

    /**
     * Catches Throwable, not Exception: UnsatisfiedLinkError and OutOfMemoryError
     * are exactly what the launch path throws, and an uncaught one takes the
     * whole process down instead of showing a message. The body runs off the main
     * thread, so file and network work in it can never freeze the interface.
     */
    private fun directorySize(dir: java.io.File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * A quiet task is background work the player did not ask for: checking the
     * update channel, reading the account, pinging servers. It must not raise
     * the busy flag - controls gated on it used to go grey on the first launch
     * and stay grey while the runtime unpacked, and the launcher looked broken.
     */
    private suspend fun runTask(label: String, silent: Boolean = false, block: suspend () -> Unit): Boolean {
        if (silent) {
            return try {
                withContext(Dispatchers.IO) { block() }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w("millida", "фоновая задача «$label» не удалась: ${error.message}")
                false
            }
        }
        state.update { it.copy(tasks = it.tasks + label) }
        return try {
            withContext(Dispatchers.IO) { block() }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            notice(error.message?.takeIf { it.isNotBlank() } ?: tr("не получилось: {label}", label) + " (" + error.javaClass.simpleName + ")", isError = true)
            false
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                state.update { current ->
                    val remaining = current.tasks.toMutableList()
                    remaining.remove(label)
                    current.copy(
                        tasks = remaining,
                        progress = if (remaining.isEmpty()) 0f else current.progress,
                        progressNote = if (remaining.isEmpty()) "" else current.progressNote,
                    )
                }
            }
        }
    }

    /**
     * A read the player did not start as a task: it never raises the global
     * busy flag, only its own area's, and its failure stays in that area as a
     * message with the next step. Only the newest load of an area may write.
     */
    private suspend fun loadArea(area: Area, block: suspend (Ticket) -> Unit) {
        val ticket = issueTicket(area)
        state.update { it.copy(loading = it.loading + area) }
        try {
            withContext(Dispatchers.IO) { kotlinx.coroutines.withTimeout(AREA_LOAD_TIMEOUT_MS) { block(ticket) } }
            ticket.commit { it.copy(errors = it.errors - area, loadedAreas = it.loadedAreas + area) }
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            Log.w("millida", "загрузка ${area.name} не уложилась в ${AREA_LOAD_TIMEOUT_MS / 1000} с")
            ticket.commit { it.copy(errors = it.errors + (area to tr("Сервер долго не отвечает — нажми «Повторить»")), loadedAreas = it.loadedAreas + area) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w("millida", "загрузка ${area.name} не удалась: ${error.message}")
            if (error.isUnauthorized()) millidaReady()
            ticket.commit { it.copy(errors = it.errors + (area to loadErrorText(error)), loadedAreas = it.loadedAreas + area) }
        } finally {
            ticket.commit { it.copy(loading = it.loading - area) }
        }
    }

    private inner class Ticket(private val area: Area, private val id: Long) {
        val current: Boolean get() = areaTickets[area] == id

        fun commit(change: (UiState) -> UiState) = state.update { if (current) change(it) else it }
    }

    private fun issueTicket(area: Area): Ticket {
        val id = ticketSeq.incrementAndGet()
        areaTickets[area] = id
        return Ticket(area, id)
    }

    /** Retires the load in flight and shows the wait before the next one starts. */
    private fun markPending(area: Area) {
        issueTicket(area)
        state.update { it.copy(loading = it.loading + area) }
    }

    /** Reads the sign-in from the vault and keeps [UiState.millidaSignedIn] in step with it. */
    private suspend fun millidaReady(): Boolean {
        val signedIn = withContext(Dispatchers.IO) { container.millidaAuth.signedIn() }
        var lost = false
        state.update {
            lost = it.millidaSignedIn && !signedIn
            when {
                it.millidaSignedIn == signedIn -> it
                signedIn -> it.copy(millidaSignedIn = true)
                else -> clearMillidaData(it).copy(millidaSignedIn = false)
            }
        }
        if (lost) {
            withContext(Dispatchers.IO) { leaveToLogin() }
            notice(tr("Сессия истекла — войди заново"), isError = true)
        }
        return signedIn
    }

    /**
     * The desktop's logoutToLogin: the Millida rows go with their session, or the next
     * start would open a signed-in shell with no token behind it. Licences and offline
     * nicks stay, they carry their own sign-in.
     */
    private fun leaveToLogin() {
        val current = state.value
        var remaining = current.accounts
        for (row in current.accounts.filter { it.kind == AccountKind.MILLIDA }) remaining = container.accounts.remove(row.id)
        val active = current.account?.takeIf { kept -> remaining.any { it.id == kept.id } } ?: remaining.firstOrNull()
        prefs.activeAccountId = active?.id.orEmpty()
        state.update {
            it.copy(
                accounts = remaining,
                account = active,
                loginGate = true,
                gameStep = false,
                sessionExpired = it.sessionExpired.takeUnless { kind -> kind == AccountKind.MILLIDA },
            )
        }
    }

    /** Everything read under one Millida account: none of it may reach the next one. */
    private fun clearMillidaData(ui: UiState): UiState = ui.copy(
        friends = emptyList(),
        friendRequests = null,
        dialogs = emptyList(),
        unreadMessages = 0,
        details = null,
        sessions = emptyList(),
        privacy = null,
        portal = null,
        wallet = null,
        walletHistory = emptyList(),
        achievements = null,
        newsFeed = emptyList(),
        nicknameDraft = "",
        errors = ui.errors - MILLIDA_AREAS,
        loadedAreas = ui.loadedAreas - MILLIDA_AREAS,
    )

    private fun dropStale(target: File) {
        if (target.exists() && !target.delete()) {
            throw IOException(tr("старый файл {name} не удалился — освободи место и повтори", target.name))
        }
    }

    private companion object {
        const val FESTIVE_ASK_MS = 30 * 60_000L
        const val FESTIVE_RETRY_MS = 60_000L
        const val PARTY_BUSY_MS = 15_000L
        const val PARTY_IDLE_MS = 60_000L
        /** What the server accepts as a texture: half a megabyte of PNG. */
        const val SKIN_LIMIT = 512 * 1024

        /** The translator loads every protocol it knows before it binds. */
        const val PROXY_WAIT_MS = 60_000L

        const val HISTORY_LIMIT = 8
        const val MEMORY_SAVE_DEBOUNCE_MS = 400L
        const val PROFILE_HEAP_FLOOR_MB = 512
        const val LOST_GAME_LOG_LINES = 200
        const val LOST_GAME_REPORT_LINES = 120
        /** A slow catalogue must not hold the start: past this the game goes on without the question. */
        // Java is set up after the files are in place: the bar stands near the end, not at 0 % for the
        // 10-15 s the runtime is unpacked after an app update (Redmi, 08.11.2026: «процентов не видно»).
        const val RUNTIME_STAGE_PROGRESS = 0.9f
        const val MOD_OFFER_CHECK_MS = 3_000L
        const val MOD_OFFER_REFRESH_MS = 20_000L
        const val MISSING_MODS_CHECK_MS = 8_000L
        const val DOWNLOAD_ESTIMATE_MS = 6_000L
        const val DOWNLOAD_NOTICE_DELAY_MS = 2_000L
        const val DOWNLOAD_NOTICE_STEP_MS = 1_000L

        const val MISSING_MODS_MAX = 8
        const val COUNTERS_PERIOD_MS = 30_000L
        /** The desktop beats every 45 s while its window is on screen (src/App.tsx). */
        const val GUEST_BEAT_MS = 45_000L

        /** Renewed an hour early, so a token taken now outlives a long evening of play. */
        const val MS_REFRESH_MARGIN_MS = 60 * 60 * 1000L
    }
}

private val OFFLINE_TEXT: String get() = tr("Нет сети — проверь подключение и нажми «Повторить»")

private val MILLIDA_AREAS = setOf(Area.FRIENDS, Area.CABINET, Area.ACCOUNT)

private inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Throwable) {
    Result.failure(error)
}

private fun List<Result<*>>.firstFailure(): Throwable? = firstNotNullOfOrNull { it.exceptionOrNull() }

private fun Throwable.causes(): Sequence<Throwable> =
    generateSequence(this) { current -> current.cause?.takeIf { it !== current } }.take(8)

private fun Throwable.isUnauthorized(): Boolean = causes().any { it is Unauthorized }

private fun Throwable.isOffline(): Boolean =
    causes().any { it is UnknownHostException || it is SocketException || it is SocketTimeoutException }

private const val AREA_LOAD_TIMEOUT_MS = 25_000L
private const val GAME_PROCESS_WAIT_MS = 8_000L

internal fun loadErrorText(error: Throwable): String = when {
    error.isUnauthorized() -> tr("Вход Millida истёк — войди заново")
    error.causes().any { it is UnknownHostException || it is java.net.ConnectException } -> OFFLINE_TEXT
    error.isOffline() -> tr("Связь оборвалась — нажми «Повторить», докачаем")
    else -> error.message?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
        ?: tr("Не загрузилось — нажми «Повторить»")
}

/** Site sections a phone installs into a build, and the catalogue tab each one opens. */
private val LINK_TABS = mapOf(
    "mods" to CatalogTab.MODS,
    "texture-packs" to CatalogTab.RESOURCE_PACKS,
    "shaders" to CatalogTab.SHADERS,
    "data-packs" to CatalogTab.DATA_PACKS,
    "maps" to CatalogTab.MAPS,
)
