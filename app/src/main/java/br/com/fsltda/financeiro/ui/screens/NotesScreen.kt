package br.com.fsltda.financeiro.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.Note
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.components.GlassCard
import br.com.fsltda.financeiro.ui.theme.FsTheme

@Composable
fun NotesScreen(
    state: MainUiState,
    onSearchChange: (String) -> Unit,
    onAddNote: (String, () -> Unit) -> Unit,
    onEditNote: (String, String, () -> Unit) -> Unit,
    onDeleteNote: (String) -> Unit
) {
    val c = FsTheme.colors
    var draftContent by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editingText by remember { mutableStateOf("") }
    var notePendingDelete by remember { mutableStateOf<Note?>(null) }

    val filteredNotes = remember(state.notes, state.notesSearchQuery) {
        val q = state.notesSearchQuery.trim().lowercase(FinanceEngine.LOCALE_PT_BR)
        if (q.isEmpty()) state.notes
        else state.notes.filter { it.content.lowercase(FinanceEngine.LOCALE_PT_BR).contains(q) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Nova Anotação",
                        color = c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Surface(
                        color = c.primarySoft,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = if (state.notes.size == 1) "1 salva" else "${state.notes.size} salvas",
                            color = c.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = draftContent,
                    onValueChange = { draftContent = it },
                    placeholder = { Text("Lembretes financeiros, metas, observações do mês...") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = {
                        onAddNote(draftContent) { draftContent = "" }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Salvar Anotação", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (state.notes.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = state.notesSearchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Pesquisar nas anotações...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = c.primary) },
                    trailingIcon = {
                        if (state.notesSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (filteredNotes.isEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth(), padding = 24.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.StickyNote2,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (state.notes.isEmpty()) {
                                "Nenhuma anotação registrada."
                            } else {
                                "Nenhuma anotação encontrada."
                            },
                            color = c.textMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else {
            items(filteredNotes, key = { it.id }) { note ->
                val isEditing = editingId == note.id
                Surface(
                    color = c.bgCard,
                    border = BorderStroke(1.dp, if (isEditing) c.primary else c.border),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        if (isEditing) {
                            Text(
                                text = "Editando anotação",
                                color = c.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = editingText,
                                onValueChange = { editingText = it },
                                minLines = 3,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { editingId = null }) {
                                    Text("Cancelar")
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Button(
                                    onClick = {
                                        onEditNote(note.id, editingText) { editingId = null }
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Salvar edição")
                                }
                            }
                        } else {
                            Text(
                                text = note.content,
                                color = c.textMain,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = FinanceEngine.formatTimestampBR(note.createdAt),
                                    color = c.textMuted,
                                    fontSize = 11.sp
                                )
                                Row {
                                    IconButton(
                                        onClick = {
                                            editingId = note.id
                                            editingText = note.content
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = "Editar",
                                            tint = c.textMuted,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { notePendingDelete = note },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Excluir",
                                            tint = c.danger,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    notePendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text("Excluir anotação?") },
            text = { Text("Deseja excluir esta anotação permanentemente?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteNote(target.id)
                        notePendingDelete = null
                    }
                ) {
                    Text("Excluir", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { notePendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}
