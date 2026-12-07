package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.DeepMidnight
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.OceanSurface
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MistSplashScreen(
    onFinished: () -> Unit
) {
    // Pure GPU-layer Animatables (layout never shifts or re-measures -> locked 120fps)
    val logoProgress = remember { Animatable(0f) }
    val titleProgress = remember { Animatable(0f) }
    val featuresProgress = remember { Animatable(0f) }
    val taglineProgress = remember { Animatable(0f) }
    val thanksProgress = remember { Animatable(0f) }
    val creditProgress = remember { Animatable(0f) }

    val driftPx = with(LocalDensity.current) { 14.dp.toPx() }

    val infiniteTransition = rememberInfiniteTransition(label = "mist_drift")
    val mistPhase by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mist_phase"
    )
    val creditShimmer by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "credit_shimmer"
    )

    LaunchedEffect(Unit) {
        launch {
            logoProgress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
        delay(120)
        launch {
            titleProgress.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
        }
        delay(150)
        launch {
            featuresProgress.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
        }
        delay(150)
        launch {
            taglineProgress.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
        }
        delay(150)
        launch {
            thanksProgress.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
        }
        delay(150)
        launch {
            creditProgress.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
        delay(1550)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(DeepMidnight, Color(0xFF041426), DeepMidnight)
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onFinished() }
            .testTag("mist_splash_screen")
    ) {
        // Cached static dotted backdrop (zero per-frame allocations)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val stepX = w / 16f
                    val stepY = h / 28f
                    val dotRadius = 1.5.dp.toPx()
                    val brightColor = CyanMuted.copy(alpha = 0.11f)
                    val dimColor = CyanMuted.copy(alpha = 0.04f)
                    val points = ArrayList<Pair<Offset, Color>>(15 * 21)
                    for (gx in 1..15) {
                        for (gy in 4..24) {
                            points.add(
                                Offset(gx * stepX, gy * stepY) to
                                    if ((gx + gy) % 3 == 0) brightColor else dimColor
                            )
                        }
                    }
                    onDrawBehind {
                        for (i in points.indices) {
                            val (pt, col) = points[i]
                            drawCircle(color = col, radius = dotRadius, center = pt)
                        }
                    }
                }
        )

        // GPU-accelerated drifting mist glows
        Box(
            modifier = Modifier
                .size(280.dp)
                .align(Alignment.TopStart)
                .graphicsLayer {
                    translationX = size.width * (0.08f + 0.22f * mistPhase)
                    translationY = size.height * 0.22f
                }
                .drawWithCache {
                    val brush = Brush.radialGradient(
                        colors = listOf(ElectricCyan.copy(alpha = 0.18f), Color.Transparent)
                    )
                    onDrawBehind { drawCircle(brush = brush) }
                }
        )

        Box(
            modifier = Modifier
                .size(260.dp)
                .align(Alignment.BottomEnd)
                .graphicsLayer {
                    translationX = -size.width * (0.08f + 0.22f * mistPhase)
                    translationY = -size.height * 0.26f
                }
                .drawWithCache {
                    val brush = Brush.radialGradient(
                        colors = listOf(NeonEmerald.copy(alpha = 0.15f), Color.Transparent)
                    )
                    onDrawBehind { drawCircle(brush = brush) }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Logo
                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .graphicsLayer {
                            val p = logoProgress.value
                            alpha = p
                            val s = 0.90f + 0.10f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * driftPx * 0.6f
                        }
                        .clip(RoundedCornerShape(30.dp))
                        .background(OceanSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_sajib_icon_1796643127729),
                        contentDescription = stringResource(R.string.brand_display),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                // Title + Subtitle
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer {
                        val p = titleProgress.value
                        alpha = p
                        translationY = (1f - p) * driftPx
                    }
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = TextPrimary)) {
                                append("NOVAX ")
                            }
                            withStyle(SpanStyle(color = NeonEmerald)) {
                                append("SIP")
                            }
                        },
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Italic,
                        fontSize = 38.sp,
                        letterSpacing = 1.8.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(220.dp)
                            .height(2.5.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, ElectricCyan, NeonEmerald, Color.Transparent)
                                )
                            )
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.splash_subtitle),
                        style = MaterialTheme.typography.labelLarge,
                        color = CyanMuted,
                        letterSpacing = 1.4.sp,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(26.dp))

                // Feature Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = featuresProgress.value
                            alpha = p
                            translationY = (1f - p) * driftPx
                        },
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    SplashFeaturePill(Icons.Rounded.Call, stringResource(R.string.feature_hd))
                    SplashFeaturePill(Icons.Rounded.Bolt, stringResource(R.string.feature_fast))
                    SplashFeaturePill(Icons.Rounded.VerifiedUser, stringResource(R.string.feature_secure))
                    SplashFeaturePill(Icons.Rounded.Public, stringResource(R.string.feature_global))
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Tagline
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer {
                        val p = taglineProgress.value
                        alpha = p
                        translationY = (1f - p) * driftPx
                    }
                ) {
                    Text(
                        text = stringResource(R.string.splash_tagline),
                        style = MaterialTheme.typography.titleMedium,
                        fontStyle = FontStyle.Italic,
                        color = TextPrimary.copy(alpha = 0.94f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .width(170.dp)
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, NeonEmerald, Color.Transparent)
                                )
                            )
                    )
                }

                Spacer(modifier = Modifier.height(26.dp))

                // Thanks badge
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val p = thanksProgress.value
                            alpha = p
                            val s = 0.94f + 0.06f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * driftPx
                        }
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    ElectricCyan.copy(alpha = 0.16f),
                                    NeonEmerald.copy(alpha = 0.18f)
                                )
                            )
                        )
                        .padding(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.splash_thanks),
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonEmerald,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Bottom GPU-animated developer credit: DEVELOPED BY SAJIB
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = "Tap anywhere to continue",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.graphicsLayer {
                        alpha = titleProgress.value * 0.65f
                    }
                )
                Spacer(modifier = Modifier.height(14.dp))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer {
                        val p = creditProgress.value
                        alpha = p * creditShimmer
                        val s = 0.96f + 0.04f * creditShimmer
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * driftPx * 0.8f
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .width(116.dp)
                            .height(1.5.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        ElectricCyan,
                                        NeonEmerald,
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.splash_credit),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 2.6.sp,
                        color = CyanMuted,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun SplashFeaturePill(
    icon: ImageVector,
    label: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(76.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(ElectricCyan.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 11.sp,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp
        )
    }
}
