package com.example.ui

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.WallpaperPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun drawableResForWallpaperPreset(preset: WallpaperPreset): Int? = when (preset) {
    WallpaperPreset.VELO_AURORA -> R.drawable.img_wall_velo
    WallpaperPreset.IPHONE_GLASS -> R.drawable.img_wall_iphone
    WallpaperPreset.CHROME_MATERIAL -> R.drawable.img_wall_chrome
    WallpaperPreset.OPERA_NEON -> R.drawable.img_wall_opera
    WallpaperPreset.NONE, WallpaperPreset.CUSTOM_PHOTO -> null
}

/**
 * Renders the user's selected bundled or custom device wallpaper with optional GPU blur (API 31+)
 * and adaptive scrim so foreground chrome, shortcuts, and typography remain readable in all themes.
 */
@Composable
fun VeloWallpaperBackground(
    appearanceConfig: BrowserAppearanceConfig,
    isPrivateMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val baseBg = MaterialTheme.colorScheme.background

    if (isPrivateMode || !appearanceConfig.hasActiveWallpaper) {
        Box(modifier = modifier.background(baseBg))
        return
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appearanceConfig.wallpaperBlurDp > 0.5f) {
        Modifier.blur(appearanceConfig.wallpaperBlurDp.dp)
    } else {
        Modifier
    }

    Box(modifier = modifier.background(baseBg)) {
        val bundledRes = drawableResForWallpaperPreset(appearanceConfig.wallpaperPreset)
        if (bundledRes != null) {
            Image(
                painter = painterResource(id = bundledRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
            )
        } else if (appearanceConfig.wallpaperPreset == WallpaperPreset.CUSTOM_PHOTO &&
            appearanceConfig.customWallpaperPath.isNotBlank()
        ) {
            val customBitmap by produceState<ImageBitmap?>(
                initialValue = null,
                key1 = appearanceConfig.customWallpaperPath
            ) {
                value = withContext(Dispatchers.IO) {
                    try {
                        val file = File(appearanceConfig.customWallpaperPath)
                        if (file.exists()) {
                            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                        } else {
                            null
                        }
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
            customBitmap?.let { bmp ->
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                )
            }
        }

        // Smooth dim scrim + top/bottom edge vignette for crisp legibility
        val dimAlpha = appearanceConfig.wallpaperDimAlpha.coerceIn(0f, 0.85f)
        val extraPreApi31Softening = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && appearanceConfig.wallpaperBlurDp > 1f) {
            (appearanceConfig.wallpaperBlurDp / 24f) * 0.22f
        } else {
            0f
        }
        val effectiveAlpha = (dimAlpha + extraPreApi31Softening).coerceIn(0f, 0.90f)
        val scrimBase = if (baseBg.red + baseBg.green + baseBg.blue > 1.5f) {
            baseBg
        } else {
            Color(0xFF060910)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            scrimBase.copy(alpha = (effectiveAlpha + 0.14f).coerceAtMost(0.92f)),
                            scrimBase.copy(alpha = effectiveAlpha),
                            scrimBase.copy(alpha = (effectiveAlpha + 0.16f).coerceAtMost(0.94f))
                        )
                    )
                )
        )
    }
}
