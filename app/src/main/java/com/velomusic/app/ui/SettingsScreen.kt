package com.velomusic.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.ui.theme.Velo

/**
 * The one settings screen: everything that used to be scattered under the library now
 * lives in four cards, in the same magazine language as the rest of the app. Back arrow
 * and the system back gesture; no dialogs, no popups.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onSignOut: () -> Unit
) {
    var licensesOpen by remember { mutableStateOf(false) }
    var privacyOpen by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavStackInset)
    ) {
        item { SettingsHeader(onBack) }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "테마 및 화면") {
                    ThemeSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    FlowSpeedSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(
                    title = "개인화",
                    hint = "앱 전체는 라이트로 두고 재생 화면만 어둡게 볼 수 있습니다"
                ) {
                    PersonalizationSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "음악 검색 방식",
                    hint = "한국 IP에서 VPN 없이 바로 동작하는 방식만 넣었습니다"
                ) {
                    MusicSearchSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "고급 오디오 & 이퀄라이저") {
                    EqualizerPanel()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(
                    title = "실험실",
                    hint = "이 기기의 안드로이드 오디오 처리와 바로 연결됩니다"
                ) {
                    LabSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "유튜브 계정 및 앱 정보") {
                    YouTubeAccountCard(onOpenLogin = onOpenLogin, onSignOut = onSignOut)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(12.dp))
                    InfoRow(
                        icon = VeloIcons.Info,
                        title = "앱 정보",
                        subtitle = "VeloMusic v" + UpdateChecker.currentVersion()
                    )
                    UpdateCard(Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(8.dp))
                    InfoRow(
                        icon = VeloIcons.Queue,
                        title = "오픈소스 라이선스",
                        subtitle = "라이선스 정보 보기",
                        onClick = { licensesOpen = !licensesOpen }
                    )
                    if (licensesOpen) {
                        Text(
                            "NewPipeExtractor v0.27.1 · GPLv3\n" +
                                "jump3r 1.0.5 (LAME MP3 인코더) · LGPL-2.1+\n" +
                                "AndroidX, Media3, OkHttp, Coil · Apache-2.0\n" +
                                "Haze · Apache-2.0\n\n" +
                                "jump3r는 MP3로 저장할 때만 쓰이고, 앱은 수정하지 않은 라이브러리를 " +
                                "그대로 포함합니다. 원본은 git.iem.at/sciss/jump3r 에 있습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted,
                            modifier = Modifier
                                .padding(vertical = 8.dp)
                                .animateContentSize()
                        )
                    }
                    InfoRow(
                        icon = VeloIcons.Check,
                        title = "개인정보 처리방침",
                        subtitle = "이 기기에만 저장되는 정보",
                        onClick = { privacyOpen = !privacyOpen }
                    )
                    if (privacyOpen) {
                        Text(
                            "재생 기록, 좋아요, 재생목록, 설정은 이 기기 안에만 저장됩니다. " +
                                "유튜브에 로그인한 경우에만 로그인 쿠키가 기기의 암호화된 저장소에 " +
                                "보관되고, 음악 검색과 스트림 조회를 위해 유튜브·iTunes·LRCLIB에 " +
                                "요청이 나갑니다. 그 요청에는 곡 제목과 아티스트만 담기고, 계정 " +
                                "정보나 재생 기록은 보내지 않습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted,
                            modifier = Modifier
                                .padding(vertical = 8.dp)
                                .animateContentSize()
                        )
                    }
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(
                    title = "추천 제외",
                    hint = "차단한 곡은 추천·자동 재생·오늘의 믹스에서 빠집니다"
                ) {
                    BlocklistSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "데이터 관리", hint = "지운 내용은 되돌릴 수 없습니다") {
                    DataSection()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "재생") {
                    CanvasMotionSection()
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    RemotePlaybackSection()
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    AutoPlaySection()
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    CacheRow()
                }
            }
        }

        item {
            Text(
                "설정은 이 기기에만 저장되고 계정과는 연결되지 않습니다.\n" +
                    "MP3 변환에는 LAME 기반 인코더(jump3r, LGPL)를 사용합니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 20.dp)
            )
        }
    }
}

@Composable
private fun SettingsHeader(onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 16.dp, top = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Velo.Surface)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                VeloIcons.Back,
                contentDescription = "뒤로",
                tint = Velo.Text,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "설정",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, letterSpacing = (-1.3).sp),
                color = Velo.Text
            )
        }
    }
}
