package org.lauderdalebaptist.attenders

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class Screen { Setup, ChurchSetup, Login, Attendance }

private fun startScreen(prefs: Prefs): Screen = when {
    prefs.serverAddress.isBlank() -> Screen.Setup
    prefs.churchId.isBlank() -> Screen.ChurchSetup
    else -> Screen.Login
}

@Composable
fun AttendersRoot(prefs: Prefs, repository: Repository) {
    var screen by remember { mutableStateOf(startScreen(prefs)) }
    var helper by remember { mutableStateOf<Helper?>(null) }

    when (screen) {
        Screen.Setup -> ServerSetupScreen(
            initial = prefs.serverAddress,
            onSaved = { address ->
                prefs.serverAddress = address
                screen = startScreen(prefs)
            },
        )
        Screen.ChurchSetup -> ChurchSetupScreen(
            churches = repository.state().churches,
            selectedId = prefs.churchId,
            onSaved = { churchId ->
                prefs.churchId = churchId
                screen = Screen.Login
            },
        )
        Screen.Login -> LoginScreen(
            repository = repository,
            onLoggedIn = {
                helper = it
                screen = Screen.Attendance
            },
            onChangeServer = { screen = Screen.Setup },
            onChangeChurch = { screen = Screen.ChurchSetup },
        )
        Screen.Attendance -> {
            val current = helper
            if (current == null) {
                screen = Screen.Login
            } else if (prefs.churchId.isBlank()) {
                screen = Screen.ChurchSetup
            } else {
                AttendanceScreen(
                    repository = repository,
                    helper = current,
                    churchId = prefs.churchId,
                    onChangeServer = { screen = Screen.Setup },
                )
            }
        }
    }
}

@Composable
private fun ServerSetupScreen(initial: String, onSaved: (String) -> Unit) {
    var address by remember { mutableStateOf(initial) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Computer address", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text("Enter the Windows computer IP address on this Wi-Fi. The app remembers the last address.")
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("IP address") },
            singleLine = true,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (address.isNotBlank()) onSaved(address.trim()) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save")
        }
    }
}

@Composable
private fun ChurchSetupScreen(
    churches: List<Church>,
    selectedId: String,
    onSaved: (String) -> Unit,
) {
    var selected by remember { mutableStateOf(selectedId.ifBlank { churches.firstOrNull()?.id.orEmpty() }) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Which church?", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text("The app remembers this church the same way it remembers the computer address.")
        Spacer(Modifier.height(16.dp))
        churches.forEach { church ->
            val chosen = selected == church.id
            Text(
                text = church.code,
                fontSize = 24.sp,
                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = church.id }
                    .padding(vertical = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (selected.isNotBlank()) onSaved(selected) },
            modifier = Modifier.fillMaxWidth(),
            enabled = selected.isNotBlank(),
        ) {
            Text("Save")
        }
    }
}

@Composable
private fun LoginScreen(
    repository: Repository,
    onLoggedIn: (Helper) -> Unit,
    onChangeServer: () -> Unit,
    onChangeChurch: () -> Unit,
) {
    var helpers by remember { mutableStateOf(repository.state().helpers) }
    var selected by remember { mutableStateOf(helpers.firstOrNull()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        helpers = withContext(Dispatchers.IO) { repository.refreshHelpers() }
        if (selected == null) selected = helpers.firstOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Text("Who is marking attendance?", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(helpers, key = { it.id }) { helper ->
                val chosen = selected?.id == helper.id
                Text(
                    text = helper.name,
                    fontSize = 24.sp,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selected = helper }
                        .padding(vertical = 12.dp),
                )
            }
        }
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error ?: "", color = MaterialThemeError)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            enabled = !busy && selected != null,
            onClick = {
                val helper = selected ?: return@Button
                busy = true
                error = null
                scope.launch {
                    try {
                        val loggedIn = withContext(Dispatchers.IO) {
                            repository.login(helper.name, password)
                        }
                        onLoggedIn(loggedIn)
                    } catch (ex: Exception) {
                        error = ex.message ?: "Login failed"
                    } finally {
                        busy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Log in")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onChangeChurch) { Text("Change Church") }
            TextButton(onClick = onChangeServer) { Text("Change computer address") }
        }
    }
}

private val MaterialThemeError = androidx.compose.ui.graphics.Color(0xFFB00020)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttendanceScreen(
    repository: Repository,
    helper: Helper,
    churchId: String,
    onChangeServer: () -> Unit,
) {
    val guess = remember(churchId) { Guessing.guessForChurch(churchId) }
    var state by remember { mutableStateOf(repository.state()) }
    var serviceId by remember { mutableStateOf(guess.serviceId) }
    var serviceDate by remember { mutableStateOf(guess.serviceDate) }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Person?>(null) }
    var removing by remember { mutableStateOf<Person?>(null) }
    var closing by remember { mutableStateOf(false) }
    var closeWarning by remember { mutableStateOf(false) }
    var closeMessage by remember { mutableStateOf<String?>(null) }
    var passwordDialog by remember { mutableStateOf(false) }
    var resetDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var personMenuId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun reload() {
        state = repository.state()
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { repository.syncNow() }
        reload()
        while (true) {
            delay(8000)
            withContext(Dispatchers.IO) { repository.syncNow() }
            reload()
        }
    }

    val roster = state.people.filter { it.churchId == churchId }
    val lastNameColumns = remember(roster) {
        Names.splitIntoColumns(Names.groupedByLastName(roster))
    }
    val present = remember(state, churchId, serviceId, serviceDate) {
        val session = state.sessions.firstOrNull {
            it.churchId == churchId && it.serviceId == serviceId && it.serviceDate == serviceDate
        }
        if (session == null) emptySet()
        else state.marks.filter { it.sessionId == session.id }.map { it.personId }.toSet()
    }
    val services = state.services.filter { it.churchId == churchId }
    val service = services.firstOrNull { it.id == serviceId } ?: services.firstOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${helper.name} · ${present.size} present") },
                actions = {
                    TextButton(onClick = { menuOpen = true }) { Text("More") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Change password") },
                            onClick = {
                                menuOpen = false
                                passwordDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Reset a helper password") },
                            onClick = {
                                menuOpen = false
                                resetDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Computer address") },
                            onClick = {
                                menuOpen = false
                                onChangeServer()
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                orderedServices(services).forEach { item ->
                    val selected = item.id == (service?.id ?: serviceId)
                    val label = serviceButtonLabel(item.name)
                    if (selected) {
                        Button(onClick = { serviceId = item.id }) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { serviceId = item.id }) { Text(label) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = {
                    serviceDate = LocalDate.parse(serviceDate).minusDays(1).toString()
                }) { Text("Previous day") }
                Spacer(Modifier.width(8.dp))
                Text(serviceDate, fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    serviceDate = LocalDate.parse(serviceDate).plusDays(1).toString()
                }) { Text("Next day") }
            }
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LastNameColumn(
                    groups = lastNameColumns.first,
                    present = present,
                    personMenuId = personMenuId,
                    onPersonMenuId = { personMenuId = it },
                    onToggle = { person, checked ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                repository.setPresent(
                                    churchId,
                                    serviceId,
                                    serviceDate,
                                    person.id,
                                    checked,
                                )
                            }
                            reload()
                        }
                    },
                    onRename = { editing = it },
                    onRemove = { removing = it },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    LastNameColumn(
                        groups = lastNameColumns.second,
                        present = present,
                        personMenuId = personMenuId,
                        onPersonMenuId = { personMenuId = it },
                        onToggle = { person, checked ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    repository.setPresent(
                                        churchId,
                                        serviceId,
                                        serviceDate,
                                        person.id,
                                        checked,
                                    )
                                }
                                reload()
                            }
                        },
                        onRename = { editing = it },
                        onRemove = { removing = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { showAdd = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add person") }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            if (present.size < 3) {
                                closeMessage = "A service cannot be marked complete with fewer than three people present."
                            } else if (present.size < 5) {
                                closeWarning = true
                            } else {
                                closing = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Send Service Report") }
                }
            }
        }
    }

    if (showAdd) {
        PersonDialog(
            title = "Add person",
            onDismiss = { showAdd = false },
            onSave = { first, last ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        repository.addPerson(churchId, first, last, serviceId, serviceDate)
                    }
                    reload()
                    showAdd = false
                }
            },
        )
    }
    editing?.let { person ->
        PersonDialog(
            title = "Rename person",
            initialFirst = person.firstName,
            initialLast = person.lastName.orEmpty(),
            onDismiss = { editing = null },
            onSave = { first, last ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        repository.renamePerson(person, first, last)
                    }
                    reload()
                    editing = null
                }
            },
        )
    }
    removing?.let { person ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${person.displayName()}?") },
            text = { Text("This removes the person from this church roster.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { repository.removePerson(person) }
                        reload()
                        removing = null
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (closeWarning) {
        AlertDialog(
            onDismissRequest = { closeWarning = false },
            title = { Text("Attendance may not be complete") },
            text = { Text("Fewer than five people are marked present. You can go back and keep marking, or finish anyway.") },
            confirmButton = {
                TextButton(onClick = {
                    closeWarning = false
                    closing = true
                }) { Text("Finish anyway") }
            },
            dismissButton = {
                TextButton(onClick = { closeWarning = false }) { Text("Keep marking") }
            },
        )
    }
    if (closing) {
        LaunchedEffect(closing) {
            val synced = withContext(Dispatchers.IO) {
                repository.closeService(churchId, serviceId, serviceDate)
                repository.syncNow()
            }
            reload()
            closing = false
            closeMessage = if (synced) {
                "Service closed."
            } else {
                "Cannot connect to the computer. The email cannot be sent yet. The upload will happen when the computer is available again."
            }
        }
    }
    closeMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { closeMessage = null },
            title = { Text("Service") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { closeMessage = null }) { Text("OK") } },
        )
    }
    if (passwordDialog) {
        ChangePasswordDialog(
            onDismiss = { passwordDialog = false },
            onSave = { current, newPassword ->
                repository.changePassword(current, newPassword)
            },
        )
    }
    if (resetDialog) {
        ResetPasswordDialog(
            helpers = state.helpers,
            onDismiss = { resetDialog = false },
            onSave = { target, admin, newPassword ->
                repository.resetPassword(target.id, target.name, admin, newPassword)
            },
        )
    }
}

private val SERVICE_ABBREVIATIONS = listOf(
    "Sunday Afternoon" to "SA",
    "Sunday School" to "SS",
    "Sunday Morning" to "SM",
    "Sunday Evening" to "SE",
    "Wednesday Evening" to "WE",
    "Thursday Evening" to "RE",
)

private fun serviceButtonLabel(name: String): String {
    return SERVICE_ABBREVIATIONS.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second ?: name
}

private fun orderedServices(services: List<ChurchService>): List<ChurchService> {
    val remaining = services.toMutableList()
    val ordered = mutableListOf<ChurchService>()
    SERVICE_ABBREVIATIONS.forEach { (name, _) ->
        val match = remaining.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (match != null) {
            ordered.add(match)
            remaining.remove(match)
        }
    }
    ordered.addAll(remaining.sortedBy { it.sortOrder })
    return ordered
}

@Composable
private fun LastNameColumn(
    groups: List<LastNameGroup>,
    present: Set<String>,
    personMenuId: String?,
    onPersonMenuId: (String?) -> Unit,
    onToggle: (Person, Boolean) -> Unit,
    onRename: (Person) -> Unit,
    onRemove: (Person) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        groups.forEach { group ->
            item(key = "heading-${group.heading}") {
                Text(
                    text = group.heading,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                )
            }
            items(group.people, key = { it.id }) { person ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        IconButton(onClick = { onPersonMenuId(person.id) }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(
                            expanded = personMenuId == person.id,
                            onDismissRequest = { onPersonMenuId(null) },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                onClick = {
                                    onPersonMenuId(null)
                                    onRename(person)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Remove") },
                                onClick = {
                                    onPersonMenuId(null)
                                    onRemove(person)
                                },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onToggle(person, person.id !in present) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = person.id in present,
                            onCheckedChange = { checked -> onToggle(person, checked) },
                        )
                        Text(person.firstName, fontSize = 22.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonDialog(
    title: String,
    initialFirst: String = "",
    initialLast: String = "",
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var first by remember { mutableStateOf(initialFirst) }
    var last by remember { mutableStateOf(initialLast) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(first, { first = it }, label = { Text("First name") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(last, { last = it }, label = { Text("Last name (optional)") }, singleLine = true)
                if (error != null) Text(error ?: "", color = MaterialThemeError)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (first.isBlank()) {
                    error = "First name is required."
                } else {
                    onSave(first, last)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChangePasswordDialog(
    onDismiss: () -> Unit,
    onSave: suspend (String, String) -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change password") },
        text = {
            Column {
                OutlinedTextField(
                    current,
                    { current = it },
                    label = { Text("Current password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    next,
                    { next = it },
                    label = { Text("New password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                if (error != null) Text(error ?: "", color = MaterialThemeError)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (next.length < 4) {
                    error = "Password must be at least four characters."
                } else {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { onSave(current, next) }
                            onDismiss()
                        } catch (ex: Exception) {
                            error = ex.message
                        }
                    }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ResetPasswordDialog(
    helpers: List<Helper>,
    onDismiss: () -> Unit,
    onSave: suspend (Helper, String, String) -> Unit,
) {
    var selected by remember { mutableStateOf(helpers.firstOrNull()) }
    var admin by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset a helper password") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                helpers.forEach { helper ->
                    Text(
                        helper.name,
                        fontWeight = if (selected?.id == helper.id) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = helper }
                            .padding(vertical = 6.dp),
                    )
                }
                OutlinedTextField(
                    admin,
                    { admin = it },
                    label = { Text("Admin override password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    next,
                    { next = it },
                    label = { Text("New password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                if (error != null) Text(error ?: "", color = MaterialThemeError)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val helper = selected
                if (helper == null || next.length < 4) {
                    error = "Choose a helper and enter a new password of at least four characters."
                } else {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { onSave(helper, admin, next) }
                            onDismiss()
                        } catch (ex: Exception) {
                            error = ex.message
                        }
                    }
                }
            }) { Text("Reset") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
