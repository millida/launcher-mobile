package net.millida.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

import net.millida.launcher.core.i18n.tr
private class OnboardingStep(
    val icon: MillidaIcon,
    val tone: MHeroTone,
    val title: String,
    val text: String,
)

private fun onboardingSteps(bundled: Boolean, accentTone: MHeroTone): List<OnboardingStep> = listOf(
    OnboardingStep(
        icon = MIcons.box,
        tone = MHeroTone.Daily,
        title = tr("Всё ставится само"),
        text = if (bundled) {
            tr("Java и графика распакуются при первом запуске — один раз")
        } else {
            tr("Java и графика скачаются при первом запуске игры — один раз")
        },
    ),
    OnboardingStep(
        icon = MIcons.chest,
        tone = accentTone,
        title = tr("Сборка — твоя игра"),
        text = tr("Версия, моды и память у каждой свои"),
    ),
    OnboardingStep(
        icon = MIcons.users,
        tone = MHeroTone.Wardrobe,
        title = tr("Аккаунт Millida"),
        text = tr("Скин и плащ на серверах, друзья и облако сборок"),
    ),
    OnboardingStep(
        icon = MIcons.hand,
        tone = MHeroTone.Shop,
        title = tr("Управление под тебя"),
        text = tr("В игре: «Меню» → «Настроить управление»"),
    ),
)

/** The first run: what the launcher does by itself and where things live. */
@Composable
fun Onboarding(
    bundledRuntime: Boolean,
    onDone: () -> Unit,
    onTour: (() -> Unit)? = null,
    stats: Boolean = true,
    onStats: (Boolean) -> Unit = {},
    onAnswers: (Map<String, String>) -> Unit = {},
) {
    val colors = millida
    val accentTone = MHeroTone.server(colors.accent)
    val steps = remember(bundledRuntime, accentTone) { onboardingSteps(bundledRuntime, accentTone) }
    // The last page is the optional survey (desktop OnboardingSurvey): three questions and the statistics switch.
    val pager = rememberPagerState(pageCount = { steps.size + 1 })
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == steps.size
    val answers = remember { mutableStateMapOf<String, String>() }
    val finish: (() -> Unit) -> () -> Unit = { then -> { onAnswers(answers.toMap()); then() } }

    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = screenPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandLockup(signSize = 22.dp, color = colors.fg, modifier = Modifier.weight(1f))
                if (!last) MTextButton(tr("Пропустить"), onClick = finish(onDone))
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                if (page < steps.size) {
                    StepPage(steps[page], current = page == pager.currentPage)
                } else {
                    SurveyPage(answers, stats, onStats)
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = screenPadding, end = screenPadding, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProgressSquares(count = steps.size + 1, current = pager.currentPage)
                Spacer(Modifier.height(20.dp))
                MPrimaryButton(
                    text = if (last) tr("Начать") else tr("Дальше"),
                    onClick = {
                        if (last) {
                            finish(onDone)()
                        } else {
                            scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                        }
                    },
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth(),
                    icon = if (last) MIcons.play else MIcons.arrowRight,
                    size = MButtonSize.Large,
                )
                if (last && onTour != null) {
                    Spacer(Modifier.height(8.dp))
                    MTextButton(tr("Показать лобби"), onClick = finish(onTour), icon = MIcons.info)
                }
            }
        }
    }
}

@Composable
private fun StepPage(step: OnboardingStep, current: Boolean) {
    val colors = millida
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        StepScene(step, current)
        Spacer(Modifier.height(32.dp))
        Text(
            step.title,
            style = MillidaType.screenTitle,
            color = colors.fg,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            step.text,
            style = MillidaType.body.copy(fontSize = MillidaType.rowTitle.fontSize),
            color = colors.fgMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StepScene(step: OnboardingStep, current: Boolean) {
    val reduced = LocalReducedMotion.current
    val rest = remember { mutableFloatStateOf(0f) }
    val hop: State<Float>? = if (current && !reduced) {
        rememberInfiniteTransition(label = "onboarding-hop").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(MillidaMotion.hop, easing = LinearEasing)),
            label = "onboarding-hop-phase",
        )
    } else {
        null
    }
    Box(Modifier.size(width = 196.dp, height = 176.dp), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .size(width = 196.dp, height = 150.dp)
                .pixelSole(rest)
                .pixelSurface(
                    fill = step.tone.plate,
                    cut = MillidaCut.plate,
                    frame = PixelFrame(
                        outline = step.tone.outline,
                        outlineWidth = 3.dp,
                        top = MillidaPixel.tileTop,
                        topWidth = 4.dp,
                        bottom = MillidaPixel.tileBottom,
                        bottomWidth = 5.dp,
                    ),
                    dots = true,
                ),
            contentAlignment = Alignment.Center,
        ) {
            MIcon(
                step.icon,
                size = 96.dp,
                color = MillidaPixel.white,
                modifier = Modifier.graphicsLayer { translationY = hopAt(hop?.value ?: 0f).dp.toPx() * 2f },
            )
        }
    }
}

@Composable
private fun ProgressSquares(count: Int, current: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until count) {
            ProgressSquare(on = index == current)
        }
    }
}

@Composable
private fun ProgressSquare(on: Boolean) {
    val colors = millida
    val reduced = LocalReducedMotion.current
    val stretch by animateDpAsState(
        targetValue = if (on) 28.dp else 10.dp,
        animationSpec = tween(if (reduced) 1 else MillidaMotion.base, easing = MillidaMotion.steps(3)),
        label = "onboarding-square",
    )
    Box(
        Modifier
            .size(width = stretch, height = 10.dp)
            .pixelSurface(if (on) colors.accent else colors.borderStrong, 2.dp),
    )
}

private class SurveyQuestion(val key: String, val title: String, val options: List<Pair<String, String>>)

/** Three optional questions; a second tap takes the answer back. Answers leave only with the statistics on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SurveyPage(answers: MutableMap<String, String>, stats: Boolean, onStats: (Boolean) -> Unit) {
    val colors = millida
    val questions = listOf(
        SurveyQuestion("heard", tr("Откуда узнал о Millida?"), listOf("youtube" to "YouTube", "tiktok" to "TikTok", "friends" to tr("От друзей"), "search" to tr("Поиск"), "other" to tr("Другое"))),
        SurveyQuestion("plays", tr("Во что больше играешь?"), listOf("survival" to tr("Выживание"), "mods" to tr("Моды и сборки"), "servers" to tr("Сервера"), "pvp" to "PvP", "build" to tr("Строю"))),
        SurveyQuestion("license", tr("Есть лицензия Minecraft?"), listOf("yes" to tr("Есть"), "no" to tr("Нет"), "unsure" to tr("Не знаю"))),
    )
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = screenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(tr("Пара вопросов"), style = MillidaType.screenTitle, color = colors.fg)
        for (question in questions) {
            Text(question.title, style = MillidaType.rowTitle, color = colors.fg)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((value, label) in question.options) {
                    MChip(label, selected = answers[question.key] == value, onClick = {
                        if (answers[question.key] == value) answers.remove(question.key) else answers[question.key] = value
                    })
                }
            }
        }
        MSwitchRow(tr("Статистика использования"), tr("Версия, железо, вылеты, нажатия. Без паролей и файлов"), stats, onStats)
    }
}
