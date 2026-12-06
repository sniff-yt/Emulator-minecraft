package com.movtery.zalithlauncher.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.components.breathing

@Composable
fun EmptyLoadingScreen(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Image(
                // [Dark mod] 启动图标轻微“呼吸”，系统关闭动画时静止
                modifier = Modifier.size(58.dp).breathing(amount = 0.06f, periodMillis = 1400),
                painter = painterResource(R.drawable.img_launcher),
                contentDescription = stringResource(R.string.generic_loading)
            )
            LinearWavyProgressIndicator(
                modifier = Modifier.width(128.dp),
                wavelength = 32.dp
            )
        }
    }
}
