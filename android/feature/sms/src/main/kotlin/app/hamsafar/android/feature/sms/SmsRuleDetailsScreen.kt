package app.hamsafar.android.feature.sms

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsRuleDetailsScreen(
    rule: SmsRuleRecord?,
    onBack: () -> Unit = {},
    onSave: (SmsRuleRecord) -> Unit = {},
    onApprove: (String) -> Unit = {},
    onPause: (String) -> Unit = {},
    onResume: (String) -> Unit = {},
    onDelete: (String) -> Unit = {},
    onHistory: (SmsRuleRecord) -> Unit = {},
) {
    var name by remember { mutableStateOf(rule?.name ?: "") }
    var sender by remember { mutableStateOf(rule?.senderCondition.value ?: "") }
    var status by remember { mutableStateOf(rule?.status ?: SmsRuleStatus.proposed) }
    var keywordCondition by remember { mutableStateOf("") }
    var discountThreshold by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Rule Details",
            style = MaterialTheme.typography.titleLarge,
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Rule name") },
            modifier = Modifier.fillMaxWidth(),
            enabled = status != SmsRuleStatus.active && status != SmsRuleStatus.deleted,
        )

        OutlinedTextField(
            value = sender,
            onValueChange = { sender = it },
            label = { Text("Sender (brand / short code)") },
            modifier = Modifier.fillMaxWidth(),
            enabled = status != SmsRuleStatus.active && status != SmsRuleStatus.deleted,
        )

        // conditions
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Conditions", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = keywordCondition,
                onValueChange = { keywordCondition = it },
                label = { Text("Keyword (e.g. discount, promo)") },
                modifier = Modifier.fillMaxWidth(),
                enabled = status != SmsRuleStatus.active && status != SmsRuleStatus.deleted,
            )
            OutlinedTextField(
                value = discountThreshold,
                onValueChange = { discountThreshold = it },
                label = { Text("Discount threshold %") },
                modifier = Modifier.fillMaxWidth(),
                enabled = status != SmsRuleStatus.active && status != SmsRuleStatus.deleted,
            )
        }

        // schedule actions
        SectionHeader("Actions")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                SmsRuleStatus.proposed -> {
                    Button(onClick = { onApprove(rule!!.ruleId) }) { Text("Approve") }
                    Button(onClick = { onDelete(rule.ruleId) }) { Text("Delete") }
                }
                SmsRuleStatus.approved -> {
                    Button(onClick = { onApprove(rule!!.ruleId) }) { Text("Activate") }
                    Button(onClick = { onPause(rule.ruleId) }) { Text("Pause") }
                }
                SmsRuleStatus.active -> {
                    Button(onClick = { onPause(rule.ruleId) }) { Text("Pause") }
                    Button(onClick = { onDelete(rule.ruleId) }) { Text("Delete") }
                }
                SmsRuleStatus.paused -> {
                    Button(onClick = { onResume(rule!!.ruleId) }) { Text("Resume") }
                    Button(onClick = { onDelete(rule.ruleId) }) { Text("Delete") }
                }
                SmsRuleStatus.failed -> {
                    Button(onClick = { onResume(rule!!.ruleId) }) { Text("Retry") }
                }
                SmsRuleStatus.deleted -> { Text("Deleted", style = MaterialTheme.typography.bodySmall) }
            }
        }

        Button(onClick = { onHistory(rule ?: SmsRuleRecord(ruleId = "", name = "", status = "", specJson = "", createdInstruction = null, approvedAtEpochMs = null, createdAtEpochMs = 0, updatedAtEpochMs = 0)) }) { Text("History") }

        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
}
