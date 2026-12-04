package com.solerunner26.zeusreader.ui.account

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.solerunner26.zeusreader.account.UserAccountStore
import com.solerunner26.zeusreader.account.UserProfile
import com.solerunner26.zeusreader.account.saveAvatarImage
import com.solerunner26.zeusreader.ui.components.Eyebrow
import com.solerunner26.zeusreader.ui.components.GradientCard
import com.solerunner26.zeusreader.ui.components.PrimaryButton
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.TextAction
import com.solerunner26.zeusreader.ui.components.ZeusChip
import com.solerunner26.zeusreader.ui.components.ZeusTextField
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme

private val EDUCATION_OPTIONS = listOf("School", "Diploma", "Graduate", "Post-Graduate", "Other")

@Composable
private fun AccountScaffold(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    val c = ZeusTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        GradientCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(ZeusSpacing.xl)) {
            Column(verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                Eyebrow("ZeusReader account", color = c.onAccent)
                Text(title, style = ZeusTheme.type.display, color = c.onAccent)
                Text(subtitle, style = ZeusTheme.type.body, color = c.onAccent.copy(alpha = 0.88f))
            }
        }
        content()
    }
}

/** Inline success/error banner instead of loose floating text. */
@Composable
private fun AccountBanner(text: String, isError: Boolean) {
    val c = ZeusTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ZeusShapes.card)
            .background(if (isError) c.roseTint else c.tint)
            .padding(horizontal = ZeusSpacing.cardPadding, vertical = ZeusSpacing.md)
    ) {
        Text(
            text,
            style = ZeusTheme.type.body,
            color = if (isError) c.rose else c.accentInk
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileFields(
    profile: UserProfile,
    onChange: (UserProfile) -> Unit,
    showUsername: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
        ZeusTextField(profile.firstName, { onChange(profile.copy(firstName = it)) }, label = "First name", modifier = Modifier.fillMaxWidth())
        ZeusTextField(profile.lastName, { onChange(profile.copy(lastName = it)) }, label = "Last name", modifier = Modifier.fillMaxWidth())
        ZeusTextField(profile.city, { onChange(profile.copy(city = it)) }, label = "City", modifier = Modifier.fillMaxWidth())
        ZeusTextField(profile.mobile, { onChange(profile.copy(mobile = it)) }, label = "Mobile number", modifier = Modifier.fillMaxWidth())
        Eyebrow("Education")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm), verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
            EDUCATION_OPTIONS.forEach { option ->
                ZeusChip(option, profile.education == option, { onChange(profile.copy(education = option)) }, outline = profile.education != option)
            }
        }
        if (showUsername) {
            ZeusTextField(profile.username, { onChange(profile.copy(username = it)) }, label = "Username", modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Numeric field for PINs and birthdates (digits only, phone keypad). */
@Composable
private fun DigitsField(value: String, onChange: (String) -> Unit, label: String, max: Int, secret: Boolean = false) {
    ZeusTextField(
        value,
        { onChange(it.filter { ch -> ch.isDigit() }.take(max)) },
        label = label,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (secret) androidx.compose.ui.text.input.KeyboardType.NumberPassword else androidx.compose.ui.text.input.KeyboardType.Number
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun RegisterScreen(onRegistered: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    var profile by remember { mutableStateOf(UserProfile()) }
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AccountScaffold(
        title = "Create your account",
        subtitle = "One quick form and a 4-digit PIN. Everything stays private on this phone."
    ) {
        SectionCard(title = "About you") {
            ProfileFields(profile, { profile = it }, showUsername = false)
            DigitsField(profile.birthDdMmYy, { profile = profile.copy(birthDdMmYy = it) }, "Birthdate (DDMMYY), e.g. 050895", 6)
            Text("Your mobile number and birthdate let you reset the PIN if you forget it.", style = ZeusTheme.type.caption, color = ZeusTheme.colors.muted)
        }
        SectionCard(title = "Your PIN") {
            DigitsField(pin, { pin = it }, "Create a 4-digit PIN", UserAccountStore.PIN_LENGTH, secret = true)
            DigitsField(pin2, { pin2 = it }, "Type the PIN again", UserAccountStore.PIN_LENGTH, secret = true)
            if (pin2.length == UserAccountStore.PIN_LENGTH) {
                Text(
                    if (pin == pin2) "✓ PINs match" else "PINs don't match yet",
                    style = ZeusTheme.type.label,
                    color = if (pin == pin2) ZeusTheme.colors.ok else ZeusTheme.colors.rose
                )
            }
        }
        error?.let { AccountBanner(it, isError = true) }
        PrimaryButton(
            label = "Create account & start reading",
            onClick = {
                val err = store.registerWithPin(profile, pin, pin2)
                if (err == null) onRegistered() else error = err
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Accounts made before PINs existed: confirm the mobile number once and choose a PIN. */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    var mobile by remember { mutableStateOf("") }
    var birth by remember { mutableStateOf(store.profile().birthDdMmYy) }
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AccountScaffold(
        title = "Switch to a PIN",
        subtitle = "ZeusReader now opens with a simple 4-digit PIN instead of a username and password."
    ) {
        SectionCard(title = "Confirm it's you") {
            DigitsField(mobile, { mobile = it }, "Registered mobile number", 15)
            DigitsField(birth, { birth = it }, "Birthdate (DDMMYY)", 6)
        }
        SectionCard(title = "Choose your PIN") {
            DigitsField(pin, { pin = it }, "New 4-digit PIN", UserAccountStore.PIN_LENGTH, secret = true)
            DigitsField(pin2, { pin2 = it }, "Type the PIN again", UserAccountStore.PIN_LENGTH, secret = true)
        }
        error?.let { AccountBanner(it, isError = true) }
        PrimaryButton(
            label = "Save PIN",
            onClick = {
                val err = store.setupPin(mobile, birth, pin, pin2)
                if (err == null) onLoggedIn() else error = err
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Full-screen lock: Bolt says hello, four dots and a big number pad. "Forgot PIN?" resets it with the
 * registered mobile number and birthdate.
 */
@Composable
fun PinLockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    val profile = remember { store.profile() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var entered by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    val shake = remember { androidx.compose.animation.core.Animatable(0f) }
    val c = ZeusTheme.colors
    androidx.activity.compose.BackHandler(enabled = true) { if (forgot) forgot = false }
    if (forgot) {
        var mobile by remember { mutableStateOf("") }
        var birth by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var pin2 by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AccountScaffold(title = "Reset your PIN", subtitle = "Use the mobile number and birthdate from your profile.") {
            SectionCard {
                DigitsField(mobile, { mobile = it }, "Registered mobile number", 15)
                DigitsField(birth, { birth = it }, "Birthdate (DDMMYY)", 6)
                DigitsField(pin, { pin = it }, "New 4-digit PIN", UserAccountStore.PIN_LENGTH, secret = true)
                DigitsField(pin2, { pin2 = it }, "Type the new PIN again", UserAccountStore.PIN_LENGTH, secret = true)
            }
            err?.let { AccountBanner(it, isError = true) }
            PrimaryButton("Reset PIN & open", {
                val e = store.resetPin(mobile, birth, pin, pin2)
                if (e == null) onUnlocked() else err = e
            }, modifier = Modifier.fillMaxWidth())
            TextAction("Back to PIN", onClick = { forgot = false })
        }
        return
    }
    fun press(d: String) {
        if (checking || entered.length >= UserAccountStore.PIN_LENGTH) return
        entered += d
        message = null
        if (entered.length == UserAccountStore.PIN_LENGTH) {
            checking = true
            scope.launch {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { store.unlock(entered) }
                if (ok) {
                    onUnlocked()
                } else {
                    val wait = store.lockedForSeconds()
                    message = if (wait > 0) "Too many tries. Wait $wait seconds or reset your PIN." else "Wrong PIN. Try again."
                    for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, androidx.compose.animation.core.tween(55))
                    entered = ""
                }
                checking = false
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = ZeusSpacing.gutter, vertical = ZeusSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ZeusSpacing.md)
    ) {
        Spacer(Modifier.weight(0.4f))
        com.solerunner26.zeusreader.ui.mascot.OwlMascot(ZeusSizes.mascotMedium + ZeusSpacing.xl)
        Text(
            if (profile.firstName.isNotBlank()) "Welcome back, ${profile.firstName}" else "Welcome back",
            style = ZeusTheme.type.title,
            color = c.ink,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Text("Enter your PIN", style = ZeusTheme.type.body, color = c.muted)
        Row(
            horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.lg),
            modifier = Modifier
                .graphicsLayer { translationX = shake.value * density }
                .semantics { contentDescription = "${entered.length} of ${UserAccountStore.PIN_LENGTH} digits entered" }
        ) {
            repeat(UserAccountStore.PIN_LENGTH) { i ->
                Box(
                    Modifier
                        .size(ZeusSpacing.md)
                        .clip(ZeusShapes.circle)
                        .background(if (i < entered.length) c.accent else c.line)
                )
            }
        }
        Box(Modifier.heightIn(min = ZeusSpacing.xl)) {
            message?.let { Text(it, style = ZeusTheme.type.label, color = c.rose, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        Spacer(Modifier.weight(0.2f))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.lg)) {
                row.forEach { k ->
                    Box(
                        Modifier
                            .size(ZeusSizes.pinKey)
                            .clip(ZeusShapes.circle)
                            .then(
                                if (k.isEmpty()) Modifier
                                else Modifier
                                    .background(if (k == "⌫") Color.Transparent else c.card)
                                    .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                        if (k == "⌫") { entered = entered.dropLast(1) } else press(k)
                                    }
                                    .semantics { contentDescription = if (k == "⌫") "Delete" else k }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (k.isNotEmpty()) Text(k, style = ZeusTheme.type.title, color = c.ink)
                    }
                }
            }
        }
        TextAction("Forgot PIN?", onClick = { forgot = true })
        Spacer(Modifier.weight(0.3f))
    }
}

@Composable
fun AccountProfileScreen(
    onBack: () -> Unit,
    onLoggedOut: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    var profile by remember { mutableStateOf(store.profile()) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val c = ZeusTheme.colors
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val path = saveAvatarImage(context, uri)
            if (path != null) {
                store.setAvatarPath(path)
                profile = profile.copy(avatarPath = path)
                isError = false
                message = "Profile photo updated."
            } else {
                isError = true
                message = "Could not save that image. Please try another one."
            }
        }
    }
    AccountScaffold(
        title = "My account",
        subtitle = "Edit your details, change your photo, or manage your account."
    ) {
        SectionCard {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)
            ) {
                AvatarPreview(profile = profile, onClick = { picker.launch("image/*") })
                Text(profile.displayName, style = ZeusTheme.type.headline, color = c.ink)
                TextAction("Change profile photo", onClick = { picker.launch("image/*") })
            }
        }
        SectionCard(title = "Registration details") {
            ProfileFields(profile, { profile = it }, showUsername = false)
            DigitsField(profile.birthDdMmYy, { profile = profile.copy(birthDdMmYy = it) }, "Birthdate (DDMMYY) — used to reset your PIN", 6)
        }
        message?.let { AccountBanner(it, isError = isError) }
        PrimaryButton(
            label = "Save changes",
            onClick = {
                val err = store.updateProfile(profile)
                isError = err != null
                message = err ?: "Saved."
            },
            modifier = Modifier.fillMaxWidth()
        )
        SectionCard(title = "Account actions") {
            SecondaryButton(label = "Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
            SecondaryButton(
                label = "Lock now",
                onClick = { store.lockNow(); onLoggedOut() },
                modifier = Modifier.fillMaxWidth()
            )
            if (!confirmDelete) {
                SecondaryButton(
                    label = "Remove my profile and account",
                    onClick = { confirmDelete = true },
                    danger = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(
                    "This deletes your account and profile photo from this phone. Your books stay in the library.",
                    style = ZeusTheme.type.caption,
                    color = c.rose
                )
                SecondaryButton(
                    label = "Yes, delete my account",
                    onClick = { store.deleteAccount(); onDeleted() },
                    danger = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextAction("Keep my account", onClick = { confirmDelete = false })
            }
        }
    }
}

@Composable
fun AvatarPreview(profile: UserProfile, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = ZeusTheme.colors
    val bitmap = remember(profile.avatarPath) {
        profile.avatarPath.takeIf { it.isNotBlank() }?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    Box(
        modifier = modifier
            .size(ZeusSizes.avatarXl)
            .clip(ZeusShapes.circle)
            .background(c.glow)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = "Profile photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                profile.displayName.ifBlank { "Z" }.take(1).uppercase(),
                style = ZeusTheme.type.display,
                color = c.accentInk
            )
        }
    }
}
