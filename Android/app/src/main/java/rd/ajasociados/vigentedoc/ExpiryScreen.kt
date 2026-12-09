package rd.ajasociados.vigentedoc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Vigencia: los documentos con fecha de vencimiento, del más urgente al más lejano. */
@Composable
fun ExpiryScreen(store: DocStore) {
    var show by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<PersonalDocument?>(null) }
    var all by remember { mutableStateOf(true) }
    val everyone = all || store.members.isEmpty()
    val source = if (everyone) store.documents else store.profileDocuments
    val dated = source.filter { it.expiry != null }.sortedBy { it.expiry }
    fun owner(d: PersonalDocument) = if (everyone) store.ownerName(d.owner) else null

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { ScreenTitle(T("Vigencia", "Validity")) }
        if (store.members.isNotEmpty()) item { ProfileBar(store, all) { all = it } }
        dated.firstOrNull { it.status != Validity.EXPIRED }?.let { next ->
            item {
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Brand.navy, Brand.blue)), RoundedCornerShape(24.dp))
                    .clickable { show = next.id }.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(T("PRÓXIMO VENCIMIENTO", "NEXT TO EXPIRE"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(next.displayTitle + (owner(next)?.let { " · $it" } ?: ""), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(shortDays(next.expiry!!).replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(longDate(next.expiry), color = Color.White.copy(alpha = 0.9f))
                }
            }
        }
        listOf(Validity.EXPIRED, Validity.SOON, Validity.RENEW_SOON, Validity.VALID).forEach { status ->
            val list = dated.filter { it.status == status }
            if (list.isNotEmpty()) {
                item(key = status.name) {
                    Text(when (status) {
                        Validity.EXPIRED -> T("Vencidos", "Expired"); Validity.SOON -> T("Vencen este mes", "Expiring this month")
                        Validity.RENEW_SOON -> T("Vencen en menos de 6 meses", "Expiring within 6 months"); else -> T("Vigentes", "Valid")
                    }, color = status.color, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
                }
                items(list, key = { it.id }) { d ->
                    Row(Modifier.fillMaxWidth().panel().clickable { show = d.id }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(d.kind.icon, null, tint = d.kind.category.color)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.displayTitle, fontWeight = FontWeight.SemiBold)
                            Text(longDate(d.expiry!!) + (owner(d)?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(shortDays(d.expiry!!), color = status.color, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        if (dated.isEmpty()) item {
            Column(Modifier.fillMaxWidth().panel().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(T("Nada que vigilar todavía", "Nothing to watch yet"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(T("Cuando un documento tenga fecha de vencimiento aparecerá aquí, del más urgente al más lejano.",
                    "When a document has an expiry date it shows up here, from the most urgent to the furthest away."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val undated = source.size - dated.size
        if (undated > 0) item {
            Text(TF("{0} documento(s) sin fecha de vencimiento (actas, títulos, contratos…).",
                "{0} document(s) with no expiry date (certificates, degrees, contracts…).", undated),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
    show?.let { id -> store.documents.firstOrNull { it.id == id }?.let { d -> DocumentDetail(store, d, onClose = { show = null }, onEdit = { edit = it }) } ?: run { show = null } }
    edit?.let { d -> DocumentEditor(store, d) { edit = null } }
}
