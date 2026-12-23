package app.hamsafar.android.feature.sms

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextStyle
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsDashboardScreen(
    onBack: () -> Unit = {},
    store: SmsLocalStore = rememberSmsLocalStore(),
    onCreateRule: (SmsRuleRecord) -> Unit = {},
    onRuleSelected: (SmsRuleRecord) -> Unit = {},
) {
    var permission by remember { mutableStateOf(SmsPermissions.hasSmsPermission()) }
    var showRequest by remember { mutableStateOf(false) }
    var ruleFilter by remember { mutableStateOf(SmsRuleStatus.active) }
    var refreshKey by remember { mutableStateOf(0) }

    // request permission if needed
    if (!permission) {
        showRequest = true
    }
    if (showRequest) {
        SmsPermissions.requestSmsPermission(
            remember { androidx.activity.ComponentActivity() },
        )
    }

    // fetch active/paused rules filtered
    val rulesList = if (permission) {
        val all = store.allRules()
        if (ruleFilter == SmsRuleStatus.active) {
            all.filter { it.status == SmsRuleStatus.active }
        } else if (ruleFilter == SmsRuleStatus.paused) {
            all.filter { it.status == SmsRuleStatus.paused }
        } else all
    } else emptyList()

    // recent matches
    val matches = if (permission) store.recentMatches(20) else emptyList()

    LaunchedEffect(permission) {
        permission = SmsPermissions.hasSmsPermission()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            Text(
                text = "SMS Monitoring",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (!permission) {
                OutlinedButton(onClick = { showRequest = true }) { Text("Request") }
            } else {
                Text("• ${rulesList.size} rules · ${matches.size} matches", style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (!permission) {
            Text("RECEIVE_SMS permission required for SMS monitoring", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else {
            // active rules
            if (rulesList.isNotEmpty()) {
                SectionHeader("Active Rules")
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(rulesList, key = { it.ruleId }) { rule ->
                        RuleRow(rule = rule, onSelect = { onRuleSelected(rule) })
                    }
                }
            } else {
                Text("No active rules", style = MaterialTheme.typography.bodyMedium)
            }

            // recent matches
            if (matches.isNotEmpty()) {
                SectionHeader("Recent Matches")
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(matches, key = { it.matchId }) { match ->
                        MatchRow(match = match)
                    }
                }
            } else {
                Text("No recent matches", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
fun RuleRow(rule: SmsRuleRecord, onSelect: () -> Unit) {
    MaterialCard(
        modifier = Modifier.fillMaxWidth(),
        elevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = Overflow.Ellipsis,
                )
                Text(
                    text = rule.status.name,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = "Sender: ${rule.senderCondition.value}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = Overflow.Ellipsis,
            )
            OutlinedButton(onClick = onSelect) { Text("Details") }
        }
    }
}

@Composable
fun MatchRow(match: SmsMatchRecord) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Confidence: ${match.confidenceScore} (${match.confidenceBucket})",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "Rule: ${match.ruleId}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
