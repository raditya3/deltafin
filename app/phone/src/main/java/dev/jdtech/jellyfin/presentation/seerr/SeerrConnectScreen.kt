package dev.jdtech.jellyfin.presentation.seerr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.setup.components.LoadingButton
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.presentation.connect.SeerrConnectAction
import dev.jdtech.jellyfin.seerr.presentation.connect.SeerrConnectState
import dev.jdtech.jellyfin.seerr.presentation.connect.SeerrConnectViewModel

@Composable
fun SeerrConnectScreen(
    navigateBack: () -> Unit,
    viewModel: SeerrConnectViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.load() }

    SeerrConnectScreenLayout(
        state = state,
        onAction = { action ->
            if (action is SeerrConnectAction.OnBackClick) navigateBack()
            viewModel.onAction(action)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeerrConnectScreenLayout(
    state: SeerrConnectState,
    onAction: (SeerrConnectAction) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(SeerrR.string.seerr)) },
                navigationIcon = {
                    IconButton(onClick = { onAction(SeerrConnectAction.OnBackClick) }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = stringResource(CoreR.string.navigate_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(MaterialTheme.spacings.default)
                    .widthIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            val login = state.login
            val connectedAddress = state.connectedAddress
            when {
                login != null -> LoginForm(login, state, onAction)
                connectedAddress != null -> Connected(connectedAddress, state, onAction)
                else -> AddressForm(state, onAction)
            }
        }
    }
}

@Composable
private fun ColumnScope.Connected(
    address: String,
    state: SeerrConnectState,
    onAction: (SeerrConnectAction) -> Unit,
) {
    Text(
        text = stringResource(SeerrR.string.seerr_connected, address),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(text = stringResource(SeerrR.string.seerr_connected_message))
    // Logs in again if the session has expired
    LoadingButton(
        text = stringResource(SeerrR.string.seerr_reconnect),
        onClick = { onAction(SeerrConnectAction.OnConnectClick(address)) },
        isLoading = state.isLoading,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = { onAction(SeerrConnectAction.OnDisconnectClick) },
        enabled = !state.isLoading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = stringResource(SeerrR.string.seerr_disconnect))
    }
    ErrorText(state)
}

@Composable
private fun ColumnScope.AddressForm(
    state: SeerrConnectState,
    onAction: (SeerrConnectAction) -> Unit,
) {
    var address by rememberSaveable { mutableStateOf("") }
    val connect = {
        if (address.isNotBlank()) onAction(SeerrConnectAction.OnConnectClick(address))
    }

    Text(text = stringResource(SeerrR.string.seerr_connect_message))
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.isLoading,
        label = { Text(text = stringResource(SeerrR.string.seerr_connect_address)) },
        leadingIcon = {
            Icon(painter = painterResource(CoreR.drawable.ic_server), contentDescription = null)
        },
        isError = state.error != null,
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
            ),
        keyboardActions = KeyboardActions(onGo = { connect() }),
    )
    ErrorText(state)
    LoadingButton(
        text = stringResource(SeerrR.string.seerr_connect),
        onClick = connect,
        isLoading = state.isLoading,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ColumnScope.LoginForm(
    login: SeerrConnection.NeedsPassword,
    state: SeerrConnectState,
    onAction: (SeerrConnectAction) -> Unit,
) {
    var accountType by rememberSaveable(login) { mutableStateOf(login.accountTypes.first()) }
    var username by rememberSaveable { mutableStateOf("") }
    val password = rememberTextFieldState()
    val logIn = {
        onAction(
            SeerrConnectAction.OnLoginClick(username.trim(), password.text.toString(), accountType),
        )
    }

    Text(text = stringResource(SeerrR.string.seerr_login_message))
    if (login.accountTypes.size > 1) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            login.accountTypes.forEachIndexed { index, type ->
                SegmentedButton(
                    selected = type == accountType,
                    onClick = { accountType = type },
                    shape = SegmentedButtonDefaults.itemShape(index, login.accountTypes.size),
                ) {
                    Text(
                        text =
                            stringResource(
                                when (type) {
                                    SeerrAccountType.JELLYFIN -> SeerrR.string.seerr_login_jellyfin
                                    SeerrAccountType.SEERR -> SeerrR.string.seerr_login_seerr
                                },
                            ),
                    )
                }
            }
        }
    }
    OutlinedTextField(
        value = username,
        onValueChange = { username = it },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.isLoading,
        label = {
            Text(
                text =
                    stringResource(
                        when (accountType) {
                            SeerrAccountType.JELLYFIN -> SeerrR.string.seerr_login_username
                            SeerrAccountType.SEERR -> SeerrR.string.seerr_login_email
                        },
                    ),
            )
        },
        leadingIcon = {
            Icon(painter = painterResource(CoreR.drawable.ic_user), contentDescription = null)
        },
        isError = state.error != null,
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType =
                    when (accountType) {
                        SeerrAccountType.JELLYFIN -> KeyboardType.Text
                        SeerrAccountType.SEERR -> KeyboardType.Email
                    },
                imeAction = ImeAction.Next,
            ),
    )
    OutlinedSecureTextField(
        state = password,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.isLoading,
        label = { Text(text = stringResource(SeerrR.string.seerr_login_password)) },
        leadingIcon = {
            Icon(painter = painterResource(CoreR.drawable.ic_lock), contentDescription = null)
        },
        isError = state.error != null,
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Go,
            ),
        onKeyboardAction = { logIn() },
    )
    ErrorText(state)
    LoadingButton(
        text = stringResource(SeerrR.string.seerr_login),
        onClick = logIn,
        isLoading = state.isLoading,
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(
        onClick = { onAction(SeerrConnectAction.OnChangeAddressClick) },
        enabled = !state.isLoading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = stringResource(SeerrR.string.seerr_change_address))
    }
}

@Composable
private fun ErrorText(state: SeerrConnectState) {
    state.error?.let { Text(text = it.asString(), color = MaterialTheme.colorScheme.error) }
}

@PreviewScreenSizes
@Composable
private fun SeerrConnectScreenLayoutPreview() {
    FindroidTheme { SeerrConnectScreenLayout(state = SeerrConnectState(), onAction = {}) }
}

@PreviewScreenSizes
@Composable
private fun SeerrConnectScreenLayoutLoginPreview() {
    FindroidTheme {
        SeerrConnectScreenLayout(
            state =
                SeerrConnectState(
                    login =
                        SeerrConnection.NeedsPassword(
                            address = "https://seerr.example.com/",
                            accountTypes = SeerrAccountType.entries,
                        ),
                ),
            onAction = {},
        )
    }
}
