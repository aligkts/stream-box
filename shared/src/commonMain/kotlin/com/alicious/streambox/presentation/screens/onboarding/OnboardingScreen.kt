package com.alicious.streambox.presentation.screens.onboarding

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alicious.streambox.presentation.components.PageIndicators
import com.alicious.streambox.presentation.components.StreamBoxGhostButton
import com.alicious.streambox.presentation.components.StreamBoxPrimaryButton
import com.alicious.streambox.presentation.components.WaveMarkBadge
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.add_playlist
import com.alicious.streambox.resources.content_disclaimer
import com.alicious.streambox.resources.have_xtream
import com.alicious.streambox.resources.onboarding_body
import com.alicious.streambox.resources.onboarding_next
import com.alicious.streambox.resources.onboarding_page2_body
import com.alicious.streambox.resources.onboarding_page2_title
import com.alicious.streambox.resources.onboarding_skip
import com.alicious.streambox.resources.onboarding_title
import com.alicious.streambox.resources.tagline
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onAddPlaylist: () -> Unit,
    onAddXtream: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 28.dp),
    ) {
        RowSkip(
            visible = pagerState.currentPage < 2,
            onSkip = {
                scope.launch { pagerState.animateScrollToPage(2) }
            },
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { page ->
            when (page) {
                0 -> SplashPage()
                1 -> ValuePage()
                else -> CtaPage(
                    onAddPlaylist = onAddPlaylist,
                    onAddXtream = onAddXtream,
                )
            }
        }

        PageIndicators(
            count = 3,
            selected = pagerState.currentPage,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = 16.dp),
        )

        if (pagerState.currentPage < 2) {
            StreamBoxPrimaryButton(
                text = stringResource(Res.string.onboarding_next),
                onClick = {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                },
            )
            Spacer(modifier = Modifier.height(28.dp))
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RowSkip(
    visible: Boolean,
    onSkip: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (visible) {
            TextButton(onClick = onSkip) {
                Text(
                    text = stringResource(Res.string.onboarding_skip),
                    color = StreamBoxColors.Muted,
                )
            }
        }
    }
}

@Composable
private fun SplashPage() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WaveMarkBadge(size = 88.dp)
        Spacer(modifier = Modifier.height(28.dp))
        Text(
            text = "StreamBox",
            style = MaterialTheme.typography.displayLarge,
            color = StreamBoxColors.Text,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(Res.string.tagline),
            style = MaterialTheme.typography.bodyLarge,
            color = StreamBoxColors.Sub,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ValuePage() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(Res.string.onboarding_page2_title),
            style = MaterialTheme.typography.displayMedium,
            color = StreamBoxColors.Text,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(Res.string.onboarding_page2_body),
            style = MaterialTheme.typography.bodyLarge,
            color = StreamBoxColors.Sub,
        )
    }
}

@Composable
private fun CtaPage(
    onAddPlaylist: () -> Unit,
    onAddXtream: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(Res.string.onboarding_title),
            style = MaterialTheme.typography.displayLarge,
            color = StreamBoxColors.Text,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(Res.string.onboarding_body),
            style = MaterialTheme.typography.bodyLarge,
            color = StreamBoxColors.Sub,
        )
        Spacer(modifier = Modifier.weight(1f))
        StreamBoxPrimaryButton(
            text = stringResource(Res.string.add_playlist),
            onClick = onAddPlaylist,
        )
        Spacer(modifier = Modifier.height(12.dp))
        StreamBoxGhostButton(
            text = stringResource(Res.string.have_xtream),
            onClick = onAddXtream,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(Res.string.content_disclaimer),
            style = MaterialTheme.typography.labelSmall,
            color = StreamBoxColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
}
