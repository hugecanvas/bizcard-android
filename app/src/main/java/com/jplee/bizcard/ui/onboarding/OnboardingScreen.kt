package com.jplee.bizcard.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.ui.backup.BackupPanel
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.rememberFolderPicker
import com.jplee.bizcard.ui.common.rememberSheetBackdropState
import com.jplee.bizcard.ui.common.sheetBackdrop
import com.jplee.bizcard.ui.common.sheetTop

@Composable
fun OnboardingScreen(
    container: AppContainer,
    onFinished: () -> Unit,
) {
    val vm: OnboardingViewModel = viewModel(factory = OnboardingViewModel.factory(container))
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                OnboardingEvent.FolderReady -> currentOnFinished()
                is OnboardingEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    val pickFolder = rememberFolderPicker(onCancelled = vm::onPickCancelled, onPicked = vm::onFolderPicked)

    WalletScreen(snackbarHostState = snackbarHostState, header = {}) { bottomPadding ->
        val backdrop = rememberSheetBackdropState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .sheetBackdrop(backdrop, MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SampleCards(Modifier.padding(top = 36.dp, bottom = 36.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = SheetShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .sheetTop(backdrop),
            ) {
                Box(contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = bottomPadding + 24.dp),
                    ) {
                        Introduction(busy = busy, onPick = pickFolder)
                        Spacer(Modifier.size(8.dp))
                        BackupPanel(enabled = !busy, onFirstRestore = onFinished)
                    }
                }
            }
        }
    }
}

@Composable
private fun Introduction(busy: Boolean, onPick: () -> Unit) {
    var showGuide by rememberSaveable { mutableStateOf(false) }
    Text(
        "명함서랍",
        fontSize = 30.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        "명함 사진 폴더를 고르면 앱에서 촬영한 사진과 폴더에 넣은 명함을 자동으로 등록해요.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        FeatureRow(
            icon = Icons.Outlined.Image,
            title = "사진만 넣으면 자동 등록",
            body = "폴더에 새 명함 사진이 들어오면 이름·회사·전화번호·이메일을 인식해 등록해요.",
        )
        FeatureRow(
            icon = Icons.Outlined.Badge,
            title = "앱 전용 전화번호부",
            body = "기본 주소록에는 저장하지 않아요. 명함서랍 안에서만 찾고 연락해요.",
        )
        FeatureRow(
            icon = Icons.Outlined.VerifiedUser,
            title = "기기 안에서만 처리",
            body = "글자는 기기 안에서 인식해요. 촬영한 원본은 선택한 폴더에 저장하고, 백업 파일은 비밀번호로 보호해요.",
        )
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GuideText("사진(Pictures) 안에 '명함' 폴더를 만들고 그 폴더를 선택하세요")
            AnimatedVisibility(visible = showGuide) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GuideText(UiTexts.NEW_FOLDER_HINT)
                    GuideText(UiTexts.galleryHint("명함"))
                }
            }
        }
    }
    Button(
        onClick = onPick,
        enabled = !busy,
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .heightIn(min = 56.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Icon(Icons.Outlined.Folder, contentDescription = null)
        }
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text("명함 사진 폴더 선택", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
    if (!showGuide) {
        TextButton(
            onClick = { showGuide = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        ) { Text("폴더 만드는 방법 보기", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun GuideText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 겹쳐 놓은 가상 명함 그림. 글자 크기 설정과 상관없이 같은 모양이고, TalkBack은 읽지 않아요. */
@Composable
private fun SampleCards(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        Box(
            modifier
                .size(width = 300.dp, height = 150.dp)
                .clearAndSetSemantics {},
        ) {
            SampleCard(
                Color(0xFFDDF3E6), Color(0xFF2C9C6A), "예시병원", "문이든", "원장",
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (-8).dp)
                    .rotate(-12f),
            )
            SampleCard(
                Color(0xFFFFC928), Color(0xFFF4552C), "가상디자인", "고은재", "대표",
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 8.dp)
                    .rotate(10f),
            )
            SampleCard(
                Color.White, Color(0xFF15BFC5), "가상누리", "이도운", "연구개발팀 팀장",
                Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun SampleCard(
    background: Color,
    accent: Color,
    company: String,
    name: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    val ink = Color(0xFF17212E)
    Box(
        modifier
            .size(width = 176.dp, height = 101.dp)
            .shadow(4.dp, RoundedCornerShape(10.dp))
            .background(background)
            .drawBehind { drawCircle(accent, radius = 34.dp.toPx(), center = Offset(size.width, 0f)) },
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(company, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, color = ink)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                Text(name, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = ink)
                Text(title, fontSize = 7.sp, lineHeight = 12.sp, color = ink, modifier = Modifier.padding(start = 6.dp))
            }
            Text("010-0000-1234", fontSize = 7.sp, lineHeight = 9.sp, color = ink, modifier = Modifier.padding(top = 8.dp))
            Text("hello@example.com", fontSize = 7.sp, lineHeight = 9.sp, color = ink)
        }
    }
}
