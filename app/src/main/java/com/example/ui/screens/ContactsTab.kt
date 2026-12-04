package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.ContactPhone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.Contact
import com.example.model.RelationshipRole
import com.example.model.TargetType
import com.example.ui.UiState
import com.example.ui.components.DatePickerModal
import com.example.util.DateTimeUtils
import com.example.util.DeviceContactEntry
import com.example.util.DeviceContactsHelper
import com.example.util.PhoneUtils
import java.util.Calendar

@Composable
fun ContactsTab(
    contactsState: UiState<List<Contact>>,
    defaultCountryCode: String,
    isSaving: Boolean,
    onSaveContact: (
        existingId: String?,
        fullName: String,
        rawPhone: String,
        role: RelationshipRole,
        targetType: TargetType,
        birthdayMonth: Int?,
        birthdayDay: Int?,
        birthdayYear: Int?,
        autoBirthdayWish: Boolean,
        onDone: () -> Unit
    ) -> Unit,
    onImportDeviceContacts: (List<DeviceContactEntry>, RelationshipRole, () -> Unit) -> Unit,
    onDeleteContact: (Contact) -> Unit,
    onPostMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasContactsPermission by remember {
        mutableStateOf(DeviceContactsHelper.hasContactsPermission(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasContactsPermission = DeviceContactsHelper.hasContactsPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showEditorSheet by remember { mutableStateOf(false) }
    var showBulkImportSheet by remember { mutableStateOf(false) }
    var editingContact by remember { mutableStateOf<Contact?>(null) }
    var prefilledName by remember { mutableStateOf("") }
    var prefilledPhone by remember { mutableStateOf("") }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted || DeviceContactsHelper.hasContactsPermission(context)
        if (hasContactsPermission) {
            showBulkImportSheet = true
        } else {
            onPostMessage("Contacts access denied. You can still add contacts manually or pick one contact at a time.")
        }
    }

    val pickContactLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            try {
                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        val pickedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val pickedNumber = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                        editingContact = null
                        prefilledName = pickedName
                        prefilledPhone = pickedNumber
                        showEditorSheet = true
                    }
                }
            } catch (e: Exception) {
                onPostMessage("Unable to read picked contact: ${e.localizedMessage ?: "Permission denied"}")
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Contacts & Groups",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "People & WhatsApp Groups • Birthdays auto-schedule at 9 AM",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (hasContactsPermission) {
                            showBulkImportSheet = true
                        } else {
                            val intent = Intent(
                                Intent.ACTION_PICK,
                                ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                            )
                            try {
                                pickContactLauncher.launch(intent)
                            } catch (_: Exception) {
                                onPostMessage("No system Contacts picker available on this device.")
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("import_contact_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContactPhone,
                        contentDescription = "Import from Android Contacts",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (hasContactsPermission) "Browse Phone" else "Pick One")
                }
            }

            if (!hasContactsPermission) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContactPhone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow Contacts Access",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Browse and bulk-import phone contacts into PingReady in seconds.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            onClick = {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("allow_contacts_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (contactsState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = contactsState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    val contacts = contactsState.data
                    if (contacts.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 72.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(64.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PersonAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "No contacts saved yet",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Add colleagues, faculty, managers, or friends so PingReady matches names and birthdays automatically.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(contacts, key = { it.id }) { contact ->
                                ContactCard(
                                    contact = contact,
                                    onEdit = {
                                        editingContact = contact
                                        prefilledName = ""
                                        prefilledPhone = ""
                                        showEditorSheet = true
                                    },
                                    onDelete = { onDeleteContact(contact) }
                                )
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                editingContact = null
                prefilledName = ""
                prefilledPhone = ""
                showEditorSheet = true
            },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Add Contact") },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_contact_fab")
        )
    }

    if (showEditorSheet) {
        ContactEditorSheet(
            existingContact = editingContact,
            initialName = editingContact?.fullName ?: prefilledName,
            initialPhone = editingContact?.phoneNumber ?: prefilledPhone,
            defaultCountryCode = defaultCountryCode,
            isSaving = isSaving,
            onSave = { name, phone, role, targetType, bMonth, bDay, bYear, autoWish ->
                onSaveContact(
                    editingContact?.id,
                    name,
                    phone,
                    role,
                    targetType,
                    bMonth,
                    bDay,
                    bYear,
                    autoWish
                ) {
                    showEditorSheet = false
                }
            },
            onDismiss = { showEditorSheet = false }
        )
    }

    if (showBulkImportSheet) {
        val savedContacts = (contactsState as? UiState.Success)?.data ?: emptyList()
        DeviceContactsImportSheet(
            existingContacts = savedContacts,
            defaultCountryCode = defaultCountryCode,
            isSaving = isSaving,
            onImportSelected = { entries, role ->
                onImportDeviceContacts(entries, role) {
                    showBulkImportSheet = false
                }
            },
            onDismiss = { showBulkImportSheet = false }
        )
    }
}

@Composable
private fun ContactCard(
    contact: Contact,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isGroup = contact.resolvedTargetType() == TargetType.GROUP
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("contact_card_${contact.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (isGroup) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isGroup) {
                    Icon(
                        imageVector = Icons.Filled.Groups,
                        contentDescription = "WhatsApp Group",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    Text(
                        text = contact.fullName.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = contact.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = contact.relationshipRole,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = when {
                        isGroup -> "WhatsApp Group • Opens group picker pre-filled"
                        contact.phoneNumber.isNotBlank() -> PhoneUtils.formatForDisplay(contact.phoneNumber)
                        else -> "No WhatsApp number yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        isGroup -> MaterialTheme.colorScheme.secondary
                        contact.phoneNumber.isNotBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.tertiary
                    }
                )

                if (!isGroup && contact.hasBirthday()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cake,
                            contentDescription = "Birthday",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = DateTimeUtils.formatBirthday(
                                month = contact.birthdayMonth!!.toInt(),
                                day = contact.birthdayDay!!.toInt(),
                                year = contact.birthdayYear?.toInt()
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        if (contact.autoBirthdayWish) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = "Auto 9 AM wish enabled",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Auto 9:00 AM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onEdit,
                modifier = Modifier.testTag("edit_contact_${contact.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Edit ${contact.fullName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_contact_${contact.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete ${contact.fullName}",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactEditorSheet(
    existingContact: Contact?,
    initialName: String,
    initialPhone: String,
    defaultCountryCode: String,
    isSaving: Boolean,
    onSave: (
        fullName: String,
        rawPhone: String,
        role: RelationshipRole,
        targetType: TargetType,
        birthdayMonth: Int?,
        birthdayDay: Int?,
        birthdayYear: Int?,
        autoBirthdayWish: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var targetType by remember(existingContact?.id) {
        mutableStateOf(existingContact?.resolvedTargetType() ?: TargetType.INDIVIDUAL)
    }
    var fullName by remember(existingContact?.id, initialName) { mutableStateOf(initialName) }
    var rawPhone by remember(existingContact?.id, initialPhone) { mutableStateOf(initialPhone) }
    var role by remember(existingContact?.id) {
        mutableStateOf(RelationshipRole.fromLabel(existingContact?.relationshipRole))
    }
    var roleMenuExpanded by remember { mutableStateOf(false) }

    var birthdayMonth by remember(existingContact?.id) {
        mutableStateOf(existingContact?.birthdayMonth?.toInt())
    }
    var birthdayDay by remember(existingContact?.id) {
        mutableStateOf(existingContact?.birthdayDay?.toInt())
    }
    var birthdayYear by remember(existingContact?.id) {
        mutableStateOf(existingContact?.birthdayYear?.toInt())
    }
    var autoBirthdayWish by remember(existingContact?.id) {
        mutableStateOf(existingContact?.autoBirthdayWish ?: true)
    }
    var showDatePicker by remember { mutableStateOf(false) }

    val isGroup = targetType == TargetType.GROUP
    val normalizedPreview = PhoneUtils.normalizeWhatsAppPhone(rawPhone, defaultCountryCode)
    val hasBirthday = !isGroup && birthdayMonth != null && birthdayDay != null
    val individualRoles = remember {
        RelationshipRole.entries.filter { it != RelationshipRole.WHATSAPP_GROUP }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = when {
                    existingContact == null && isGroup -> "Add WhatsApp Group"
                    existingContact != null && isGroup -> "Edit WhatsApp Group"
                    existingContact == null -> "Add Contact"
                    else -> "Edit Contact"
                },
                style = MaterialTheme.typography.headlineSmall
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = targetType == TargetType.INDIVIDUAL,
                    onClick = {
                        targetType = TargetType.INDIVIDUAL
                        if (role == RelationshipRole.WHATSAPP_GROUP) {
                            role = RelationshipRole.FRIEND
                        }
                    },
                    label = { Text("Individual") },
                    modifier = Modifier.testTag("contact_type_individual")
                )
                FilterChip(
                    selected = targetType == TargetType.GROUP,
                    onClick = {
                        targetType = TargetType.GROUP
                        role = RelationshipRole.WHATSAPP_GROUP
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("WhatsApp Group") },
                    modifier = Modifier.testTag("contact_type_group")
                )
            }

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text(if (isGroup) "WhatsApp Group Name" else "Full Name") },
                placeholder = { Text(if (isGroup) "e.g., Research Lab Group" else "e.g., Dr. Verma") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contact_name_input")
            )

            if (isGroup) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No phone number needed for groups. When a group reminder fires, PingReady opens WhatsApp with your draft pre-filled so you can pick the group in one tap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                OutlinedTextField(
                    value = rawPhone,
                    onValueChange = { rawPhone = it },
                    label = { Text("WhatsApp Phone Number") },
                    placeholder = { Text("10-digit or +country code") },
                    leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                    supportingText = {
                        Text(
                            text = if (normalizedPreview.isNotBlank()) {
                                "Stored as digits: $normalizedPreview (${PhoneUtils.formatForDisplay(normalizedPreview)})"
                            } else {
                                "10-digit numbers default to +$defaultCountryCode"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_phone_input")
                )

                ExposedDropdownMenuBox(
                    expanded = roleMenuExpanded,
                    onExpandedChange = { roleMenuExpanded = !roleMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = role.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Relationship Role") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = roleMenuExpanded)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(androidx.compose.material3.MenuAnchorType.PrimaryNotEditable)
                            .testTag("contact_role_dropdown")
                    )
                    ExposedDropdownMenu(
                        expanded = roleMenuExpanded,
                        onDismissRequest = { roleMenuExpanded = false }
                    ) {
                        individualRoles.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.label) },
                                onClick = {
                                    role = item
                                    roleMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Cake,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Column {
                                    Text(
                                        text = "Birthday (Optional)",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = if (hasBirthday) {
                                            DateTimeUtils.formatBirthday(birthdayMonth!!, birthdayDay!!, birthdayYear)
                                        } else {
                                            "Not set"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row {
                                if (hasBirthday) {
                                    TextButton(
                                        onClick = {
                                            birthdayMonth = null
                                            birthdayDay = null
                                            birthdayYear = null
                                        }
                                    ) {
                                        Text("Clear")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showDatePicker = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("pick_birthday_button")
                                ) {
                                    Text(if (hasBirthday) "Change" else "Pick Date")
                                }
                            }
                        }

                        if (hasBirthday) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Auto-schedule annual wish at 9:00 AM",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Creates a recurring birthday reminder automatically.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoBirthdayWish,
                                    onCheckedChange = { autoBirthdayWish = it },
                                    modifier = Modifier.testTag("auto_birthday_switch")
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    onSave(
                        fullName,
                        if (isGroup) "" else rawPhone,
                        if (isGroup) RelationshipRole.WHATSAPP_GROUP else role,
                        targetType,
                        if (isGroup) null else birthdayMonth,
                        if (isGroup) null else birthdayDay,
                        if (isGroup) null else birthdayYear,
                        autoBirthdayWish && hasBirthday
                    )
                },
                enabled = !isSaving && fullName.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_contact_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        when {
                            isGroup && existingContact == null -> "Save Group"
                            isGroup -> "Update Group"
                            existingContact == null -> "Save Contact"
                            else -> "Update Contact"
                        }
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = if (hasBirthday) {
            Calendar.getInstance().apply {
                set(Calendar.YEAR, birthdayYear ?: Calendar.getInstance().get(Calendar.YEAR))
                set(Calendar.MONTH, (birthdayMonth!! - 1))
                set(Calendar.DAY_OF_MONTH, birthdayDay!!)
            }.timeInMillis
        } else {
            null
        }
        DatePickerModal(
            initialMillis = initialMillis,
            onDateSelected = { year, monthOneBased, dayOfMonth ->
                birthdayYear = year
                birthdayMonth = monthOneBased
                birthdayDay = dayOfMonth
            },
            onDismiss = { showDatePicker = false }
        )
    }
}
