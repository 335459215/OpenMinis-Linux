package com.openminis.app.ui.settings
import com.openminis.app.ui.theme.m3Icon
import com.openminis.app.ui.theme.IosGreen

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.openminis.app.ui.glass.GlassModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import sh.calvin.reorderable.ReorderableColumn
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderRowSnapshot
import com.openminis.app.data.repository.cachedRowSnapshots
import com.openminis.app.data.repository.computeRowSnapshots
import com.openminis.app.data.repository.ProviderRefreshMarks
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.repository.ProviderTransferStore
import com.openminis.app.data.repository.ModelRefreshResult
import com.openminis.app.data.repository.BuiltinLaneRetirement
import com.openminis.app.a2a.channels.A2aAccount
import com.openminis.app.a2a.channels.A2aChannel
import com.openminis.app.a2a.channels.A2aChannelChanges
import com.openminis.app.a2a.channels.A2aChannelRepository
import com.openminis.app.a2a.channels.A2aChannelSnapshot
import android.content.Intent
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import com.openminis.app.ui.components.MinisAlertDialog
import com.openminis.app.ui.components.SwipeRowAction
import com.openminis.app.ui.components.SwipeRowActions
import com.openminis.app.logging.AppLogger
import com.openminis.app.R




@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderListScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onAddProvider: () -> Unit,
    onProviderClick: (String) -> Unit,
    onVoiceServiceClick: (String) -> Unit,
    // [T-model-catalog-aggregate] The model side of this page. The provider
    // list is "what I added"; the model list is "what I can call", merged
    // across channels. Both entries live here because that is where the user
    // thinks about providers at all.
    onModelsClick: () -> Unit,
    // [T-module-channel-in-provider-detail] A module channel opens in-app as a
    // nav destination instead of leaving for A2aSettingsActivity, so "my
    // providers" is the only front door for the rows listed here.
    onModuleChannelClick: (String) -> Unit,
) {
    val config by providerRepository.config.collectAsStateWithLifecycle()
    val credentialRevision by providerRepository.credentialRevision.collectAsStateWithLifecycle()
    // [FIX-R2-16] True while the provider configuration cannot be loaded —
    // mutations no-op, so the banner tells the user WHY the screen ignores
    // taps. Clears (and the banner disappears) on the first successful load.
    val configLoadFailed by providerRepository.configLoadFailed.collectAsStateWithLifecycle()
    val configRevision = config.revision
    // [T-provider-list-only-added] This screen lists what the user has ADDED,
    // so the resident bridge row is filtered out here rather than deleted.
    //
    // `builtin-agent2api-local` is not a channel the user added: it is the
    // host the module channels are routed through (see
    // BuiltinLaneRetirement.RESIDENT_INSTANCE_IDS — the startup purge is explicitly
    // told to keep it). It still has to EXIST: ModelFacadeRuntime,
    // ProviderModelSourceAdapter and SubAgentGatewayExt all branch on that id,
    // and model rows / group membership / agent-loop slots reference it.
    //
    // So: keep the entity, hide the row. Doing it at the top means the counts
    // in the empty state and the export dialog below also describe what the
    // user actually added.
    val instances = config.instances
        .filter { it.id !in BuiltinLaneRetirement.RESIDENT_INSTANCE_IDS }
        .toList()
    // [T-provider-list-flat] No longer grouped by provider type — see the list
    // body below. Ordered by `pinned` there instead.
    val context = LocalContext.current
    val rowSnapshots by produceState<Map<String, ProviderRowSnapshot>>(
        initialValue = providerRepository.cachedRowSnapshots(
            instances, configRevision, credentialRevision,
        ) ?: emptyMap(),
        configRevision,
        credentialRevision,
    ) {
        // First frame comes from the process-level cache; this background
        // recompute still runs to correct OAuth drift that no revision event
        // announces, and refreshes the cache for the next entry.
        value = providerRepository.computeRowSnapshots(instances, credentialRevision)
    }
    val shadowSnapshot by produceState(
        initialValue = ProviderRepository.ShadowVoiceSnapshot(emptyList(), false),
        configRevision,
        credentialRevision,
    ) {
        value = withContext(Dispatchers.Default) {
            providerRepository.shadowVoiceSnapshot()
        }
    }

    // [T-swr-provider-page] Entering the page is the designed SWR trigger:
    // instances stale for >24h refresh silently in the background; fresh ones
    // are left untouched. (The helper existed but was never called.)
    LaunchedEffect(Unit) {
        providerRepository.triggerBackgroundRefreshIfStale(this)
    }

    // [T-provider-list-module-marker] Module channels are not ProviderInstance
    // rows — they live in the a2a store (accounts hold the cookie / token).
    // `snapshot()` already filters to channels that are DEPLOYED in the bundled
    // gateway, which is exactly the rule the page states: nothing appears here
    // until it was actually added and signed in ("登录一半不显示"). Subscribing
    // to A2aChannelChanges.revision keeps the list honest when a login lands
    // while this page is on screen; the payload is an in-process counter only.
    val channelRevision by A2aChannelChanges.revision.collectAsStateWithLifecycle()
    val moduleSnapshot by produceState<A2aChannelSnapshot>(
        initialValue = A2aChannelSnapshot(),
        channelRevision,
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                A2aChannelRepository.create(context.applicationContext).snapshot()
            }.getOrDefault(A2aChannelSnapshot())
        }
    }

    var showMenu by remember { mutableStateOf(false) }
    var isSyncing by remember { mutableStateOf(false) }
    var syncMarks by remember { mutableStateOf(ProviderRefreshMarks.load(context)) }
    val syncScope = rememberCoroutineScope()

    // [#24 provider-transfer] Batch export/import: stateless facade over the
    // repository; JSON shaping lives in ProviderTransferCodec, SAF streams here.
    val transferStore = remember(providerRepository) { ProviderTransferStore(providerRepository) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingExportCount by remember { mutableStateOf(0) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri == null || json == null) return@rememberLauncherForActivityResult
        syncScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            val msg = if (ok) {
                context.getString(R.string.provider_transfer_export_success, pendingExportCount)
            } else {
                context.getString(R.string.provider_transfer_export_failed)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun syncSummary(ok: Int, noKey: Int, failed: Int): String =
        if (ok > 0 && noKey == 0 && failed == 0) {
            context.getString(R.string.provider_list_sync_all_success, ok)
        } else {
            context.getString(R.string.provider_list_sync_partial, ok, noKey, failed)
        }

    // [T-android-swipe-row-actions] Pending swipe-delete target. Held here
    // rather than per-row so the confirmation survives the row being
    // recomposed/reordered underneath it.
    var instanceToDelete by remember {
        mutableStateOf<com.openminis.app.data.model.ProviderInstance?>(null)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // [T-android-sessionlist-prefs-io] An ActivityResult callback is invoked
        // on the MAIN thread. This body unzipped the picked archive straight
        // into cacheDir (ProviderImportZip.importFromZip is a synchronous
        // stream-and-write, per entry), read the JSON, and ran
        // importInstanceJSON — a non-suspend repository write — all of it on the
        // UI thread, right where a multi-MB provider bundle stalls the frame the
        // picker's resume needs. The work now runs on Dispatchers.IO and only
        // the toasts — which need the main thread's handler — come back to it.
        syncScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val name = ProviderImportZip.queryDisplayName(context, uri).orEmpty()
                    val looksLikeZip = mime == "application/zip" ||
                        mime == "application/x-zip-compressed" ||
                        name.lowercase().endsWith(".zip")
                    if (looksLikeZip) {
                        var extractFailed = false
                        var noSupported = false
                        var ok = 0
                        var total = 0
                        ProviderImportZip.importFromZip(
                            context = context,
                            uri = uri,
                            onImportSingle = { jsonStr ->
                                // [#24] Zip entries may carry batch documents too.
                                if (transferStore.isBatchDocument(jsonStr)) {
                                    transferStore.importProvidersJSON(jsonStr)
                                        .importedLabels
                                        .joinToString(", ")
                                        .ifEmpty { null }
                                } else {
                                    providerRepository.importInstanceJSON(jsonStr)
                                }
                            },
                            onExtractFailed = { extractFailed = true },
                            onNoSupported = { noSupported = true },
                            onSummary = { o, t -> ok = o; total = t },
                        )
                        when {
                            extractFailed -> ProviderImportOutcome.ExtractFailed
                            noSupported -> ProviderImportOutcome.NoSupported
                            else -> ProviderImportOutcome.ZipSummary(ok, total)
                        }
                    } else {
                        val jsonStr = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText()
                        if (jsonStr == null) {
                            ProviderImportOutcome.ReadFailed
                        } else if (transferStore.isBatchDocument(jsonStr)) {
                            // [#24] {"version":1,"providers":[…]} batch document.
                            val summary = transferStore.importProvidersJSON(jsonStr)
                            ProviderImportOutcome.BatchImported(
                                summary.importedLabels.size,
                                summary.failed,
                                summary.firstFailure,
                            )
                        } else {
                            val label = providerRepository.importInstanceJSON(jsonStr)
                            if (label != null) ProviderImportOutcome.Imported(label)
                            else ProviderImportOutcome.Invalid
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.warning(
                        "ProviderListScreen",
                        "provider import failed: ${e.message}",
                    )
                    ProviderImportOutcome.ReadFailed
                }
            }
            val msg = when (outcome) {
                ProviderImportOutcome.ExtractFailed ->
                    context.getString(R.string.import_zip_extract_failed)
                ProviderImportOutcome.NoSupported ->
                    context.getString(R.string.import_zip_no_supported)
                is ProviderImportOutcome.ZipSummary ->
                    context.getString(R.string.import_zip_summary, outcome.ok, outcome.total)
                ProviderImportOutcome.Invalid ->
                    context.getString(R.string.provider_import_invalid)
                ProviderImportOutcome.ReadFailed ->
                    context.getString(R.string.provider_import_read_failed)
                is ProviderImportOutcome.Imported ->
                    context.getString(R.string.provider_imported, outcome.label)
                is ProviderImportOutcome.BatchImported -> when {
                    outcome.imported == 0 && outcome.failed == 0 ->
                        context.getString(R.string.provider_import_invalid)
                    outcome.failed == 0 ->
                        context.getString(R.string.provider_transfer_import_ok, outcome.imported)
                    else -> if (outcome.firstFailure != null) {
                        context.getString(
                            R.string.provider_transfer_import_partial_detail,
                            outcome.imported, outcome.failed, outcome.firstFailure,
                        )
                    } else {
                        context.getString(
                            R.string.provider_transfer_import_partial, outcome.imported, outcome.failed,
                        )
                    }
                }
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsScaffold(
        title = stringResource(R.string.provider_list_providers),
        onBack = null,
        actions = {
            // [T-sync-hidden-when-empty] The sync button refreshes the model
            // lists of every enabled provider — with none added there is nothing
            // to refresh, and `refreshAllModelsForce` returns an empty list, so a
            // tap produced a toast counting zero of nothing. An icon that can
            // only report its own uselessness does not belong on an empty page.
            if (instances.isNotEmpty()) IconButton(
                onClick = {
                    if (isSyncing) return@IconButton
                    isSyncing = true
                    syncScope.launch {
                        val msg = try {
                            val results = withContext(Dispatchers.IO) {
                                providerRepository.refreshAllModelsForce()
                            }
                            ProviderRefreshMarks.recordAll(context, results)
                            syncMarks = ProviderRefreshMarks.load(context)
                            val ok = results.count { it.second == ModelRefreshResult.SUCCESS_API }
                            val noKey = results.count { it.second == ModelRefreshResult.NO_KEY }
                            val failed = results.count {
                                it.second == ModelRefreshResult.FAILURE ||
                                    it.second == ModelRefreshResult.PRESERVED
                            }
                            syncSummary(ok, noKey, failed)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            context.getString(R.string.provider_list_sync_failed_generic)
                        } finally {
                            isSyncing = false
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = !isSyncing,
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        m3Icon(Icons.Filled.Sync),
                        contentDescription = stringResource(R.string.provider_list_sync_all),
                    )
                }
            }
            IconButton(onClick = { showMenu = true }) {
                Icon(m3Icon(Icons.Default.Add), contentDescription = stringResource(R.string.provider_list_add_provider))
            }
        },
    ) {
        // [FIX-R2-16] Persistent state banner (not dismissible — it tracks a
        // condition, not an event) shown while the provider configuration is
        // unreadable. Every config-protected mutation no-ops until a load
        // succeeds, and the same state also clears it, so a banner that lingers
        // past recovery is impossible by construction.
        if (configLoadFailed) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    m3Icon(Icons.Outlined.Warning),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.provider_list_config_load_failed_banner),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        // [T-provider-list-module-marker] The empty state must account for
        // module channels: a user whose only channels were signed in with an
        // SMS code / token / cookie has added plenty — telling them "no
        // providers configured" and hiding their channels below would be a lie.
        if (instances.isEmpty() && moduleSnapshot.channels.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp)
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = m3Icon(Icons.Outlined.VpnKey),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                )
                Text(
                    text = stringResource(R.string.provider_list_no_providers_configured),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.provider_list_add_a_provider_to_get_started),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
        } else {
            // [T-provider-list-flat] ONE flat list, no section headings. This
            // screen used to draw a "Favourites" section plus one section per
            // ProviderType — the exact "everything opened up at once" shape the
            // redesign removes: answering "how many channels do I have" meant
            // reading past four headings, and a heading per protocol made three
            // unrelated channels look like three kinds of thing.
            //
            // `pinned` changes meaning from "belongs in a separate section" to
            // "leads the list": the star still toggles it and the result is
            // immediate, with no group header needed. `sortedByDescending` is
            // stable, so unpinned rows keep their persisted `sortOrder` and
            // pinned rows keep theirs; a pin outranks a drag, which is what a
            // pin is for, and the drag is still persisted underneath.
            val orderedInstances = remember(
                instances.map { it.id }.toSet(),
                instances.filter { it.pinned }.map { it.id }.toSet(),
            ) {
                instances.sortedByDescending { it.pinned }
            }
            // [T-provider-list-module-marker] A module channel is not a
            // ProviderInstance row, so it has no place in `localOrder` (which
            // is committed to the repository as the persisted sort). It is
            // listed ABOVE the provider rows, in the a2a catalog's own order,
            // and its row is not draggable — see ModuleChannelRow.
            val moduleChannels = moduleSnapshot.channels
            val moduleAccounts = moduleSnapshot.accounts
            if (moduleChannels.isNotEmpty()) {
                SettingsSection {
                    moduleChannels.forEachIndexed { index, channel ->
                        // [T-provider-list-divider-visible] Column, not two loose
                        // siblings: the ReorderableColumn below lays out one
                        // child per item, and a divider placed beside the row
                        // inside `key {}` was measured away — pixel scans of
                        // the rendered list found pure white between two rows.
                        // A Column makes the vertical stack explicit.
                        Column {
                            key(channel.id) {
                                ModuleChannelRow(
                                    channel = channel,
                                    accounts = moduleAccounts.filter { it.channelId == channel.id },
                                    onClick = {
                                        // [T-module-channel-in-provider-detail] In-app
                                        // now: the same three tabs, reached as a
                                        // provider detail so back returns here. The
                                        // Activity is still used by the panel/login
                                        // deep links.
                                        onModuleChannelClick(channel.id)
                                    },
                                )
                            }
                            if (index < moduleChannels.lastIndex) ProviderRowDivider()
                        }
                    }
                }
            }
            // [T-provider-list-module-marker] Guarded on `isNotEmpty` so a user
            // who only has module channels does not get an empty section slab
            // under the ones above.
            if (orderedInstances.isNotEmpty()) SettingsSection {
                // [T-android-provider-reorder] Long-press a row to drag it
                // (mirrors iOS ProviderInstancesView's .onMove). ReorderableColumn,
                // not the LazyColumn variant ModelGroupsScreen uses, because this
                // screen renders inside SettingsScaffold's verticalScroll Column
                // and the lazy variant needs a LazyListState — converting the
                // whole screen would churn the empty state and the Voice Services
                // section for no user-visible gain.
                //
                // `localOrder` holds the live order so rows follow the finger; it
                // re-syncs whenever the repository emits (keyed on the ids) so an
                // import or delete is not overwritten by a stale local copy.
                // [T-provider-list-flat] The drag spans the WHOLE list, so the
                // committed order is reorderInstances(all ids) — the repository
                // keeps unmentioned ids in place, and nothing is unmentioned.
                var localOrder by remember(orderedInstances.map { it.id }) {
                    mutableStateOf(orderedInstances)
                }
                ReorderableColumn(
                    list = localOrder,
                    onSettle = { fromIndex, toIndex ->
                        localOrder = localOrder.toMutableList().apply {
                            add(toIndex, removeAt(fromIndex))
                        }
                        // [T-provider-list-flat] One list, one commit: the
                        // whole visible order goes to the repository.
                        // reorderInstances() keeps any id it was not told
                        // about in its existing relative position, so nothing
                        // outside the list is disturbed.
                        providerRepository.reorderInstances(localOrder.map { it.id })
                    },
                ) { index, instance, isDragging ->
                    key(instance.id) {
                        val snapshot = rowSnapshots[instance.id] ?: ProviderRowSnapshot()
                        // Lift the dragged row above its neighbours so it
                        // reads as "picked up" (matches ModelGroupsScreen).
                        val elevation by animateDpAsState(
                            targetValue = if (isDragging) 4.dp else 0.dp,
                            label = "provider_drag_elevation",
                        )
                        // [T-provider-list-divider-visible] The divider has to
                        // live in a Column with the row, and the drag Surface
                        // must wrap only the row: a transparent Surface around
                        // both put the 0.5dp Box on its own layer, where it
                        // rounded away to nothing.
                        Column {
                            Surface(
                                shadowElevation = elevation,
                                color = Color.Transparent,
                                modifier = Modifier.longPressDraggableHandle(),
                            ) {
                                // [T-android-swipe-row-actions] Swipe left for
                                // Edit / Delete. Edit reuses the same
                                // onProviderClick the tap already uses, and
                                // Delete routes through the SAME confirmation +
                                // removeInstance() the detail screen's "Delete
                                // Provider" button uses — no second delete path.
                                //
                                // Sits INSIDE longPressDraggableHandle, not
                                // around it: the handle needs to stay attached
                                // to the row the user presses, and the two
                                // gestures separate by axis (see SwipeRowActions).
                                SwipeRowActions(
                                    actions = listOf(
                                        SwipeRowAction(
                                            label = stringResource(R.string.common_edit),
                                            icon = Icons.Filled.Edit,
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            onClick = { onProviderClick(instance.id) },
                                        ),
                                        SwipeRowAction(
                                            label = stringResource(R.string.common_delete),
                                            icon = Icons.Filled.Delete,
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                            onClick = { instanceToDelete = instance },
                                        ),
                                    ),
                                ) {
                                    ProviderInstanceRow(
                                        instance = instance,
                                        modelCount = snapshot.modelCount,
                                        apiKey = snapshot.apiKey,
                                        isConfigured = snapshot.isConfigured,
                                        needsReauth = snapshot.needsReauth,
                                        isLoading = !snapshot.loaded,
                                        pinned = instance.pinned,
                                        onTogglePinned = {
                                            providerRepository.setInstancePinned(instance.id, !instance.pinned)
                                        },
                                        onClick = { onProviderClick(instance.id) },
                                        syncResult = syncMarks[instance.id],
                                    )
                                }
                            }
                            if (index < localOrder.size - 1) ProviderRowDivider()
                        }
                    }
                }
            }
        }

        // [T-android-provider-voice] Voice Services: runtime shadow mirror of
        // every enabled instance that owns audio-modality models (mirrors iOS
        // ProviderInstancesView's Voice Services section). Rows are read-only
        // views onto the underlying instance — no stored entity.
        val shadows = shadowSnapshot.providers
        if (shadows.isNotEmpty()) {
            SettingsSection(
                header = stringResource(R.string.voice_services_section),
                footer = if (shadowSnapshot.hasFoldedDuplicates) {
                    stringResource(R.string.voice_services_duplicate_hint)
                } else {
                    null
                },
            ) {
                shadows.forEachIndexed { index, shadow ->
                    Column {
                        ShadowVoiceRow(
                            shadow = shadow,
                            onClick = { onVoiceServiceClick(shadow.instanceId) },
                        )
                        if (index < shadows.size - 1) ProviderRowDivider()
                    }
                }
            }
        }
        // [T-model-catalog-aggregate] The model list hangs off this page, not
        // off Settings: "which models can I call" is a question about the
        // channels the user just added, and a separate settings row would make
        // it look like an unrelated feature.
        CatalogEntryRow(providerRepository, onModelsClick)

    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(modifier = Modifier.padding(bottom = 32.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMenu = false
                            onAddProvider()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(m3Icon(Icons.Default.Add), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.provider_list_add_provider), style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMenu = false
                            importLauncher.launch(
                                arrayOf(
                                    "application/json",
                                    "application/zip",
                                    "application/x-zip-compressed",
                                ),
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(m3Icon(Icons.Default.FileDownload), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.provider_list_import_provider), style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                // [#24] Batch export of ALL providers via SAF (see exportLauncher).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMenu = false
                            showExportDialog = true
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(m3Icon(Icons.Filled.FileUpload), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.provider_list_export_providers), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    // [#24] Export confirmation: keys default OFF, plaintext risk shown on flip.
    if (showExportDialog) {
        ProviderExportDialog(
            providerCount = instances.size,
            onDismiss = { showExportDialog = false },
            onConfirm = { includeApiKeys ->
                showExportDialog = false
                syncScope.launch {
                    val json = withContext(Dispatchers.IO) {
                        transferStore.exportProvidersJSON(includeApiKeys)
                    }
                    if (json == null) {
                        Toast.makeText(context, context.getString(R.string.provider_transfer_export_failed), Toast.LENGTH_SHORT).show()
                    } else {
                        pendingExportCount = instances.size
                        pendingExportJson = json
                        exportLauncher.launch(transferStore.suggestedFileName())
                    }
                }
            },
        )
    }
    // [T-android-swipe-row-actions] Swipe-delete confirms with the same dialog
    // and the same repository call as the detail page's delete button.
    instanceToDelete?.let { target ->
        ProviderDeleteDialog(
            target = target,
            onDismiss = { instanceToDelete = null },
            onConfirm = {
                providerRepository.removeInstance(target.id)
                AppLogger.info(
                    "ProviderList",
                    "Deleted provider instance ${target.id} (${target.label}) via swipe",
                )
                instanceToDelete = null
            },
        )
    }
}

