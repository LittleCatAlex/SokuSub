package com.sokusub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokusub.app.data.GlossaryRule
import com.sokusub.app.data.GlossaryStage
import com.sokusub.app.ui.components.BaButtonFill
import com.sokusub.app.ui.components.BaFlatStripCard
import com.sokusub.app.ui.components.BaPopupDialog
import com.sokusub.app.ui.components.BaSectionTag
import com.sokusub.app.ui.components.BaSlantedButton
import com.sokusub.app.ui.theme.BaColors

@Composable
fun GlossaryScreen(
    rules: List<GlossaryRule>,
    onAddRule: (source: String, target: String, stage: GlossaryStage) -> Unit,
    onToggleRule: (id: String, enabled: Boolean) -> Unit,
    onDeleteRule: (id: String) -> Unit,
    onResetDefault: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(rules, query) {
        if (query.isBlank()) rules
        else rules.filter {
            it.source.contains(query, ignoreCase = true) ||
                it.target.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "直播術語表 (${rules.size})",
                color = BaColors.Navy,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaSlantedButton(
                    text = "重置預設",
                    onClick = onResetDefault,
                    fill = BaButtonFill.WHITE,
                    slantDegrees = 0f,
                    minHeight = 36.dp
                )
                BaSlantedButton(
                    text = "＋ 新增",
                    onClick = { showAddDialog = true },
                    fill = BaButtonFill.YELLOW,
                    slantDegrees = 0f,
                    minHeight = 36.dp
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜尋原文或譯文…", fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.id }) { rule ->
                BaFlatStripCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BaSectionTag(if (rule.stage == GlossaryStage.PRE) "譯前" else "譯後")
                                Text(
                                    text = "${rule.source} → ${rule.target}",
                                    color = BaColors.Navy,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onToggleRule(rule.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = BaColors.White,
                                    checkedTrackColor = BaColors.Cyan,
                                    uncheckedThumbColor = BaColors.White,
                                    uncheckedTrackColor = BaColors.Border
                                )
                            )
                            BaSlantedButton(
                                text = "刪除",
                                onClick = { onDeleteRule(rule.id) },
                                fill = BaButtonFill.WHITE,
                                slantDegrees = 0f,
                                minHeight = 32.dp
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var src by remember { mutableStateOf("") }
        var dst by remember { mutableStateOf("") }
        var stage by remember { mutableStateOf(GlossaryStage.PRE) }

        BaPopupDialog(
            title = "新增直播術語規則",
            onDismiss = { showAddDialog = false },
            body = {
                OutlinedTextField(
                    value = src,
                    onValueChange = { src = it },
                    label = { Text("原文（例：スパチャ）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = dst,
                    onValueChange = { dst = it },
                    label = { Text("替換為（例：SC）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BaSlantedButton(
                        text = "譯前（原文）",
                        onClick = { stage = GlossaryStage.PRE },
                        fill = if (stage == GlossaryStage.PRE) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                    BaSlantedButton(
                        text = "譯後（譯文）",
                        onClick = { stage = GlossaryStage.POST },
                        fill = if (stage == GlossaryStage.POST) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            },
            footer = {
                BaSlantedButton(
                    text = "取消",
                    onClick = { showAddDialog = false },
                    fill = BaButtonFill.LIGHT_BLUE,
                    slantDegrees = 0f,
                    minHeight = 40.dp
                )
                BaSlantedButton(
                    text = "確認新增",
                    onClick = {
                        onAddRule(src, dst, stage)
                        showAddDialog = false
                    },
                    enabled = src.isNotBlank() && dst.isNotBlank(),
                    fill = BaButtonFill.YELLOW,
                    slantDegrees = 0f,
                    minHeight = 40.dp
                )
            }
        )
    }
}
