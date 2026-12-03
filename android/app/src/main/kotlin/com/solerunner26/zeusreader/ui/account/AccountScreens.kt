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

@Composable
fun RegisterScreen(onRegistered: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    var profile by remember { mutableStateOf(UserProfile()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AccountScaffold(
        title = "Create your account",
        subtitle = "One quick form and you are ready to read. Everything stays private on this phone."
    ) {
        SectionCard(title = "About you") {
            ProfileFields(profile, { profile = it }, showUsername = false)
        }
        SectionCard(title = "Your login") {
            ZeusTextField(profile.username, { profile = profile.copy(username = it) }, label = "Choose a username", modifier = Modifier.fillMaxWidth())
            ZeusTextField(
                password, { password = it }, label = "Password (min 6 characters)",
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        }
        error?.let { AccountBanner(it, isError = true) }
        PrimaryButton(
            label = "Register & start reading",
            onClick = {
                val err = store.register(profile, password)
                if (err == null) onRegistered() else error = err
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UserAccountStore(context) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var showRecovery by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    AccountScaffold(
        title = "Welcome back",
        subtitle = "Log in with the username and password you registered with."
    ) {
        SectionCard(title = "Log in") {
            ZeusTextField(username, { username = it }, label = "Username", modifier = Modifier.fillMaxWidth())
            ZeusTextField(
                password, { password = it }, label = "Password",
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        }
        message?.let { AccountBanner(it, isError = isError) }
        PrimaryButton(
            label = "Log in",
            onClick = {
                if (store.login(username, password)) {
                    onLoggedIn()
                } else {
                    isError = true
                    val wait = store.lockedForSeconds()
                    message = if (wait > 0) "Too many wrong tries. Please wait $wait seconds, or use recovery below."
                    else "Wrong username or password. Try again, or use recovery below."
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        TextAction(
            if (showRecovery) "Hide recovery" else "Forgot username or password?",
            onClick = { showRecovery = !showRecovery }
        )
        if (showRecovery) {
            SectionCard(title = "Recover with your mobile number") {
                ZeusTextField(mobile, { mobile = it }, label = "Registered mobile number", modifier = Modifier.fillMaxWidth())
                SecondaryButton(
                    label = "Find my username",
                    onClick = {
                        val found = store.findUsernameByMobile(mobile)
                        isError = found == null
                        message = if (found != null) "Your username is: $found" else "No account matches that mobile number."
                        if (found != null) username = found
                    },
                    icon = Icons.Rounded.Person,
                    modifier = Modifier.fillMaxWidth()
                )
                ZeusTextField(
                    newPassword, { newPassword = it }, label = "New password",
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                SecondaryButton(
                    label = "Reset password",
                    onClick = {
                        val err = store.resetPassword(username, mobile, newPassword)
                        isError = err != null
                        message = err ?: "Password reset. You can log in now."
                        if (err == null) password = newPassword
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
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
                if (profile.username.isNotBlank()) {
                    Text("@${profile.username}", style = ZeusTheme.type.caption, color = c.muted)
                }
                TextAction("Change profile photo", onClick = { picker.launch("image/*") })
            }
        }
        SectionCard(title = "Registration details") {
            ProfileFields(profile, { profile = it }, showUsername = false)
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
                label = "Log out",
                onClick = { store.logout(); onLoggedOut() },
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
