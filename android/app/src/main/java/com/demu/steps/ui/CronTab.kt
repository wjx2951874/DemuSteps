package com.demu.steps.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.CronOut
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
fun CronTab(token: String) {
    var enabled by remember { mutableStateOf(false) }
    var hour by remember { mutableIntStateOf(22) }
    var minute by remember { mutableIntStateOf(0) }
    var minStep by remember { mutableFloatStateOf(18000f) }
    var maxStep by remember { mutableFloatStateOf(25000f) }
    var loaded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(token) {
        try {
            val cfg = Api.getCron(token)
            enabled = cfg.enabled
            hour = cfg.hour
            minute = cfg.minute
            minStep = cfg.minStep.toFloat()
            maxStep = cfg.maxStep.toFloat()
            loaded = true
        } catch (e: Exception) {
            message = e.message
            loaded = true
        }
    }

    if (!loaded) return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        SmallTitle(text = "每天定时自动刷")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                SwitchPreference(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    title = "启用定时刷步",
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "执行时间", fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NumberPicker(
                        value = hour,
                        onValueChange = { hour = it },
                        range = 0..23,
                        label = { it.toString().padStart(2, '0') },
                        wrapAround = true,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = ":", fontSize = 20.sp, textAlign = TextAlign.Center)
                    NumberPicker(
                        value = minute,
                        onValueChange = { minute = it },
                        range = 0..59,
                        label = { it.toString().padStart(2, '0') },
                        wrapAround = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                SliderPreference(
                    value = minStep,
                    onValueChange = { minStep = it },
                    title = "步数下限",
                    valueText = minStep.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
                SliderPreference(
                    value = maxStep,
                    onValueChange = { maxStep = it },
                    title = "步数上限",
                    valueText = maxStep.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
            }
        }
        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                if (minStep > maxStep) {
                    message = "步数下限不能大于上限"
                    return@Button
                }
                scope.launch {
                    try {
                        val cfg = CronOut(
                            enabled = enabled,
                            hour = hour,
                            minute = minute,
                            minStep = minStep.toInt(),
                            maxStep = maxStep.toInt(),
                        )
                        Api.saveCron(token, cfg)
                        message = "定时配置已保存"
                    } catch (e: Exception) {
                        message = e.message
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(text = "保存定时配置") }

        if (message != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = message ?: "",
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(48.dp))
    }
}
