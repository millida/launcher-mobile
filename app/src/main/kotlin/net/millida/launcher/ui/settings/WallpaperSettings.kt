package net.millida.launcher.ui.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.millida.launcher.LauncherViewModel
import net.millida.launcher.Prefs
import net.millida.launcher.UiState
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.media.LiveWallpaper
import net.millida.launcher.core.media.OwnWallpaper
import net.millida.launcher.core.media.UiSoundEvent
import net.millida.launcher.core.media.WallpaperCard
import net.millida.launcher.core.media.WallpaperLibrary
import net.millida.launcher.ui.LocalReducedMotion
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MBusyCard
import net.millida.launcher.ui.MButtonRow
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MChip
import net.millida.launcher.ui.MConfirmDialog
import net.millida.launcher.ui.MDivider
import net.millida.launcher.ui.MErrorCard
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIconButton
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MListRow
import net.millida.launcher.ui.MLocalImage
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MRemoteImage
import net.millida.launcher.ui.MSwitchRow
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaPixel
import net.millida.launcher.ui.MillidaShape
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.PixelFrame
import net.millida.launcher.ui.home.AssetImage
import net.millida.launcher.ui.home.LiveWallpaperSheet
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface
import net.millida.launcher.ui.pressShift
import net.millida.launcher.ui.rememberPressProgress
import net.millida.launcher.ui.rememberPressed
import net.millida.launcher.ui.wellFrame
import java.io.File
import java.io.IOException

/** The desktop's still backgrounds (lib/wallpaper.ts STILLS), shipped in the app's assets. */
private class Still(val id: String, val name: String) {
    val asset: String get() = "${Prefs.STILL_FOLDER}/$id.webp"
    val thumb: String get() = "${Prefs.STILL_FOLDER}/$id-thumb.webp"
}

private val STILLS get() = listOf(
    Still("bg5", tr("Золотой час")),
    Still("bg2", tr("Уютная пещера")),
    Still("bg3", tr("Солнечный город")),
    Still("bg4", tr("У камина")),
)

private val TILE_WIDTH = 96.dp
private val TILE_ART_HEIGHT = 56.dp

private fun stillFile(context: Context, still: Still): File = File(File(context.filesDir, Prefs.STILL_FOLDER), "${still.id}.webp")

/**
 * The lobby draws a picture from a file, so a still is unpacked once next to
 * the own pictures, in a folder of its own that removing a picture never touches.
 */
private suspend fun unpackStill(context: Context, still: Still): File = withContext(Dispatchers.IO) {
    val target = stillFile(context, still)
    if (target.length() > 0) return@withContext target
    val folder = target.parentFile ?: throw IOException(tr("Нет места под фон — освободи память и повтори"))
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException(tr("Нет места под фон — освободи память и повтори"))
    val part = File(folder, "${still.id}.part")
    try {
        context.assets.open(still.asset).use { source -> part.outputStream().use { source.copyTo(it) } }
        if (!part.renameTo(target)) throw IOException(tr("Фон не сохранился — освободи память и повтори"))
        target
    } finally {
        if (part.exists()) part.delete()
    }
}

/**
 * Settings → Вид → «Фон» (Settings.tsx): the scene, the four stills, up to four
 * own pictures and a tile to add one; below, the live clips and the random mode.
 */
@Composable
internal fun BackdropSettings(state: UiState, model: LauncherViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val look = rememberLookModel()
    val lookState by look.state.collectAsStateWithLifecycle()
    var pickingLive by rememberSaveable { mutableStateOf(false) }
    val live = LiveWallpaper.of(state.liveWallpaper)
    val picture = state.wallpaperPath.takeIf { live == null }.orEmpty()
    val fail: (Exception) -> Unit = { error -> model.notice(error.message ?: tr("Фон не сохранился — выбери другой"), isError = true) }

    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val file = importWallpaper(context, uri)
                look.leaveRandom()
                val dropped = look.addToGallery(file.absolutePath)
                model.setWallpaper(file.absolutePath)
                dropped.forEach { discardWallpaper(context, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            }
        }
    }

    SettingHead(tr("Фон"))
    Spacer(Modifier.height(8.dp))
    MButtonRow {
        BackdropTile(tr("Сцена"), selected = live == null && picture.isEmpty(), onClick = {
            look.leaveRandom()
            model.setWallpaper("")
            model.setLiveWallpaper(LiveWallpaper.OFF)
        }) {
            MIcon(MIcons.grid, size = 22.dp)
        }
        STILLS.forEach { still ->
            BackdropTile(still.name, selected = picture.isNotEmpty() && picture == stillFile(context, still).absolutePath, onClick = {
                scope.launch {
                    try {
                        val file = unpackStill(context, still)
                        look.leaveRandom()
                        model.setWallpaper(file.absolutePath)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        fail(error)
                    }
                }
            }) {
                AssetImage(still.thumb, Modifier.fillMaxSize(), pixelated = false)
            }
        }
        lookState.gallery.forEach { path ->
            BackdropTile(
                tr("Свой фон"),
                selected = picture == path,
                onClick = {
                    look.leaveRandom()
                    model.setWallpaper(path)
                },
                onRemove = {
                    val rest = look.removeFromGallery(path)
                    if (picture == path) model.setWallpaper(rest.firstOrNull().orEmpty())
                    scope.launch { discardWallpaper(context, path) }
                },
            ) {
                MLocalImage(path, Modifier.fillMaxSize())
            }
        }
        BackdropTile(tr("Свой фон"), selected = false, onClick = { pickPicture.launch("image/*") }) {
            MIcon(MIcons.upload, size = 22.dp)
        }
    }
    Spacer(Modifier.height(8.dp))
    var library by rememberSaveable { mutableStateOf(false) }
    MListRow(
        title = tr("Библиотека фонов"),
        icon = MIcons.image,
        plate = false,
        onClick = { library = true },
    )
    if (library) {
        WallpaperLibrarySheet(model, gallery = lookState.gallery, onPicked = { path ->
            look.leaveRandom()
            val dropped = look.addToGallery(path)
            model.setWallpaper(path)
            scope.launch { dropped.forEach { discardWallpaper(context, it) } }
            library = false
        }, onDismiss = { library = false })
    }
    MListRow(
        title = tr("Живые обои"),
        subtitle = live?.name ?: tr("Выкл"),
        icon = MIcons.play,
        plate = false,
        onClick = { pickingLive = true },
    )
    MSwitchRow(
        tr("Случайный фон"),
        tr("Новые живые обои при каждом запуске"),
        lookState.randomWallpaper,
    ) { on -> look.setRandomWallpaper(on, model) }

    if (pickingLive) {
        LiveWallpaperSheet(
            selected = state.liveWallpaper,
            onPick = { id ->
                look.leaveRandom()
                model.setLiveWallpaper(id)
                pickingLive = false
            },
            onDismiss = { pickingLive = false },
        )
    }
}

/** Settings → Вид → «Анимация»: the dancing figure and the live background, both on by default. */
@Composable
internal fun AnimationSettings(state: UiState, model: LauncherViewModel) {
    val look = rememberLookModel()
    val lookState by look.state.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    SettingHead(tr("Анимация"))
    MSwitchRow(
        tr("Персонаж танцует"),
        if (reduced) tr("Выключено в настройках телефона") else null,
        lookState.characterDance,
        look::setCharacterDance,
    )
    MDivider()
    MSwitchRow(
        tr("Живой фон"),
        if (reduced) tr("Выключен в настройках телефона") else null,
        state.wallpaperMotion,
        model::setWallpaperMotion,
    )
}

@Composable
private fun BackdropTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    art: @Composable () -> Unit,
) {
    val colors = millida
    val interaction = remember { MutableInteractionSource() }
    val pressed by rememberPressed(interaction, if (selected) null else UiSoundEvent.Click)
    val progress = rememberPressProgress(pressed && !selected)
    Column(
        Modifier
            .width(TILE_WIDTH)
            .pressShift(progress)
            .selectable(selected, interaction, null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            Modifier
                .width(TILE_WIDTH)
                .height(TILE_ART_HEIGHT)
                .pixelSurface(
                    colors.inset,
                    MillidaCut.control,
                    if (selected) PixelFrame(outline = colors.accent, outlineWidth = 2.dp) else colors.wellFrame(),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(if (selected) 2.dp else 0.dp)
                    .clip(MillidaShape.control),
                contentAlignment = Alignment.Center,
            ) { art() }
            if (onRemove != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(24.dp)
                        .pixelSurface(MillidaPixel.textShadow, MillidaCut.badge)
                        .clickable(onClickLabel = tr("Удалить фон"), role = Role.Button, onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    MIcon(MIcons.trash, size = 14.dp, color = MillidaPixel.white)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MillidaType.small,
            color = if (selected) colors.fg else colors.fgSubtle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The shared library (desktop WallpaperLibrary): popular, new or liked, a search, «Нравится» and «Поставить». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallpaperLibrarySheet(model: LauncherViewModel, gallery: List<String>, onPicked: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = millida
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = model.wallpaperLibrary
    var sort by rememberSaveable { mutableStateOf("popular") }
    var query by rememberSaveable { mutableStateOf("") }
    var items by remember { mutableStateOf<List<WallpaperCard>?>(null) }
    var total by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(sort, query, tick) {
        if (sort == MINE) return@LaunchedEffect
        delay(if (query.isBlank()) 0 else 350)
        failed = false
        items = null
        try {
            val page = withContext(Dispatchers.IO) { library.page(sort, query, 0) }
            items = page.items
            total = page.total
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed = true
        }
    }
    MBottomSheet(onDismiss = onDismiss, title = tr("Библиотека фонов")) {
        MButtonRow {
            listOf("popular" to tr("Популярные"), "new" to tr("Новые"), "liked" to tr("Любимые"), MINE to tr("Мои")).forEach { (key, label) ->
                MChip(label, selected = sort == key, onClick = { sort = key })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (sort == MINE) {
            MyWallpapers(model, gallery)
            return@MBottomSheet
        }
        MField(value = query, onValueChange = { query = it.take(64) }, placeholder = tr("Поиск"), leadingIcon = MIcons.search, clearable = true)
        Spacer(Modifier.height(10.dp))
        val list = items
        when {
            failed -> MErrorCard(tr("Библиотека не загрузилась — повтори через минуту"), onRetry = { tick++ })
            list == null -> MBusyCard(label = tr("Загружаем"), progress = null)
            list.isEmpty() -> Text(if (query.isBlank()) tr("Фонов пока нет") else tr("Ничего не нашли"), style = MillidaType.body, color = colors.fgMuted)
            else -> {
                list.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { card ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                MRemoteImage(url = card.thumbUrl, icon = MIcons.image, modifier = Modifier.fillMaxWidth().height(96.dp), shape = MillidaShape.control)
                                Text(card.name, style = MillidaType.small, color = colors.fg, maxLines = 1)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    MPrimaryButton(
                                        if (installing == card.id) tr("Ставим…") else tr("Поставить"),
                                        onClick = {
                                            installing = card.id
                                            scope.launch {
                                                try {
                                                    val bytes = withContext(Dispatchers.IO) { library.file(card.id) }
                                                    val file = saveWallpaperBytes(context, bytes)
                                                    library.installed(card.id)
                                                    onPicked(file.absolutePath)
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    model.notice(error.message ?: tr("Фон не скачался — повтори через минуту"), isError = true)
                                                } finally {
                                                    installing = null
                                                }
                                            }
                                        },
                                        enabled = installing == null,
                                        size = MButtonSize.Small,
                                    )
                                    MIconButton(
                                        icon = MIcons.heart,
                                        onClick = {
                                            if (!model.ui.value.millidaSignedIn) {
                                                model.loginMillida()
                                                return@MIconButton
                                            }
                                            scope.launch {
                                                val liked = runCatching { withContext(Dispatchers.IO) { library.like(card.id) } }.getOrNull() ?: return@launch
                                                items = items?.map { if (it.id == card.id) it.copy(liked = liked.liked, likes = liked.likes) else it }
                                            }
                                        },
                                        tint = if (card.liked) colors.danger else colors.fgSubtle,
                                        label = tr("Нравится"),
                                    )
                                    if (card.likes > 0) Text(card.likes.toString(), style = MillidaType.small, color = colors.fgFaint)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (list.size < total) {
                    MTextButton(tr("Показать ещё"), onClick = {
                        scope.launch {
                            val more = runCatching { withContext(Dispatchers.IO) { library.page(sort, query, list.size) } }.getOrNull() ?: return@launch
                            items = list + more.items.filterNot { card -> list.any { it.id == card.id } }
                        }
                    })
                }
            }
        }
    }
}

private const val MINE = "mine"

/**
 * «Мои» (desktop WallpaperLibrary mine tab): the player's own pictures go to
 * the library after a review; the list shows each one's status and can take
 * it back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyWallpapers(model: LauncherViewModel, gallery: List<String>) {
    val colors = millida
    val scope = rememberCoroutineScope()
    val library = model.wallpaperLibrary
    val signedIn = model.ui.collectAsStateWithLifecycle().value.millidaSignedIn
    if (!signedIn) {
        Text(tr("Войди в Millida, чтобы публиковать фоны"), style = MillidaType.body, color = colors.fgMuted)
        Spacer(Modifier.height(8.dp))
        MPrimaryButton(tr("Войти"), onClick = model::loginMillida, size = MButtonSize.Small)
        return
    }
    var mine by remember { mutableStateOf<List<OwnWallpaper>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<OwnWallpaper?>(null) }
    LaunchedEffect(tick) {
        failed = null
        try {
            mine = withContext(Dispatchers.IO) { library.mine() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed = error.message ?: tr("Твои фоны не загрузились — повтори через минуту")
        }
    }

    val picked = draft
    if (picked == null) {
        if (gallery.isEmpty()) {
            Text(tr("Поставь свой фон в настройках — потом его можно опубликовать здесь"), style = MillidaType.small, color = colors.fgSubtle)
        } else {
            Text(tr("Опубликовать свой фон"), style = MillidaType.rowTitle, color = colors.fg)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                gallery.forEach { path ->
                    MLocalImage(
                        path,
                        Modifier
                            .width(96.dp)
                            .height(64.dp)
                            .clickable(onClickLabel = tr("Опубликовать"), role = Role.Button) {
                                draft = path
                                name = ""
                            },
                    )
                }
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MLocalImage(picked, Modifier.width(96.dp).height(64.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                MField(value = name, onValueChange = { name = it.take(WallpaperLibrary.NAME_MAX) }, placeholder = tr("Название"))
            }
        }
        Spacer(Modifier.height(8.dp))
        MButtonRow {
            MPrimaryButton(
                if (publishing) tr("Отправляем…") else tr("Опубликовать"),
                enabled = !publishing && name.isNotBlank(),
                size = MButtonSize.Small,
                onClick = {
                    publishing = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { library.publish(File(picked).readBytes(), name) }
                            model.notice(tr("Отправили на проверку, фон появится в библиотеке после неё"))
                            draft = null
                            tick++
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            model.notice(error.message ?: tr("Фон не отправился — повтори через минуту"), isError = true)
                        } finally {
                            publishing = false
                        }
                    }
                },
            )
            MTextButton(tr("Отмена"), onClick = { draft = null })
        }
    }
    Spacer(Modifier.height(12.dp))
    val list = mine
    when {
        failed != null -> MErrorCard(failed.orEmpty(), onRetry = { tick++ })
        list == null -> MBusyCard(label = tr("Загружаем"), progress = null)
        list.isEmpty() -> if (picked == null) Text(tr("Ты ещё не публиковал фоны"), style = MillidaType.small, color = colors.fgMuted)
        else -> list.forEach { own ->
            MListRow(
                title = own.name,
                subtitle = WallpaperLibrary.statusText(own),
                leading = { MRemoteImage(url = own.thumbUrl, icon = MIcons.image, modifier = Modifier.width(56.dp).height(40.dp), shape = MillidaShape.control) },
                trailing = { MIconButton(icon = MIcons.trash, onClick = { removing = own }, label = tr("Удалить")) },
                plate = false,
            )
        }
    }
    removing?.let { own ->
        MConfirmDialog(
            title = tr("Удалить"),
            text = tr("Убрать фон «{name}» из библиотеки?", own.name),
            confirm = tr("Удалить"),
            onConfirm = {
                removing = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { library.remove(own.id) }
                        mine = mine?.filterNot { it.id == own.id }
                        model.notice(tr("Фон убран из библиотеки"))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        model.notice(error.message ?: tr("Фон не удалился — повтори через минуту"), isError = true)
                    }
                }
            },
            onDismiss = { removing = null },
        )
    }
}
