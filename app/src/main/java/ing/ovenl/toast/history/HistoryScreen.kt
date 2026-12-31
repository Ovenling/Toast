package ing.ovenl.toast.history

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.R
import ing.ovenl.toast.model.HistoryEntry
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.favorites.*
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.*
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

@Composable
fun HistoryScreen(state: HistoryUiState, onSearch: (String) -> Unit, onRestore: (String) -> Unit,
                  onDelete: (String) -> Unit, onUndo: () -> Unit, onClear: () -> Unit,
                  onCancelClear: () -> Unit, onConfirmClear: () -> Unit, onRetry: () -> Unit,
                  onBack: () -> Unit, themeLabel: (ThemeSnapshot) -> String? = { null },historyEnabled:Boolean=true,
                  favorites:FavoritesUiState?=null,onFavorite:(SignSnapshot)->Unit={},onRetryFavoritesRead:()->Unit={},onRetryFavoriteSave:()->Unit={},onRetryFavoriteDelete:()->Unit={}) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag("history-root")) {
        val compact=maxHeight<600.dp
        Column(Modifier.fillMaxSize()) {
            CompanionHeader(stringResource(R.string.history),onBack,compact=compact)
            val empty=!state.loading && state.entries.isEmpty() && state.error==null
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("history-list"),contentPadding=PaddingValues(horizontal=16.dp)) {
                item("search") {
                    val searchLabel=stringResource(R.string.history_search)
                    OutlinedTextField(value=state.query,onValueChange=onSearch,singleLine=true,
                        placeholder={ Text(stringResource(R.string.history_search)) },
                        leadingIcon={ Icon(painterResource(R.drawable.ic_search),null,Modifier.size(26.dp),tint=ToastChrome.Secondary) },
                        shape=RoundedCornerShape(8.dp),colors=OutlinedTextFieldDefaults.colors(unfocusedContainerColor=ToastChrome.Surface),
                        modifier=Modifier.fillMaxWidth().testTag("history-search").semantics { contentDescription=searchLabel })
                }
                item("retention") { Text(stringResource(R.string.history_retention),fontSize=14.sp,lineHeight=21.sp,color=ToastChrome.Secondary,modifier=Modifier.padding(top=12.dp,bottom=18.dp)) }
                favorites?.let { saved ->
                    if(saved.readError!=null || saved.saveError!=null) item("favorite-error") {
                        FavoriteFeedback(saved.readError,saved.saveError,onRetryFavoritesRead,onRetryFavoriteSave)
                    }
                }
                if(state.loading) item("loading") { Text(stringResource(R.string.loading_history)) }
                if(empty) item("empty") {
                    val noMatches=state.query.isNotEmpty()
                    Box(Modifier.fillMaxWidth().heightIn(min=if(compact) 180.dp else 460.dp),contentAlignment=Alignment.Center) {
                        CompanionEmpty(stringResource(if(noMatches) R.string.history_no_matches else R.string.history_empty),
                            stringResource(if(noMatches) R.string.history_no_matches_help else if(historyEnabled) R.string.history_empty_help else R.string.history_empty_disabled_help),R.drawable.ic_history)
                    }
                }
                if(state.error!=null && !state.clearDialogVisible) item("error") {
                    Column {
                        Text(stringResource(R.string.history_operation_failure),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                        TextButton(onClick=onRetry) { Text(stringResource(R.string.retry)) }
                    }
                }
                items(state.entries,key={ it.id }) { entry ->
                    val label=compactThemeName(themeLabel(entry.sign.theme) ?: stringResource(if(entry.sign.theme==ThemeCatalog.classic) R.string.classic_theme else R.string.custom_theme))
                    SavedSignRow(entry.id,entry.sign,entry.lastShownAt,label,
                        entry.id !in state.busyIds && !state.clearInFlight && !state.undoInFlight,{onRestore(entry.id)},{onDelete(entry.id)},
                        favoriteSaved=favorites?.savedSigns?.contains(entry.sign)==true,
                        favoriteBusy=favorites?.savingSigns?.contains(entry.sign)==true,
                        favoriteAvailable=favorites!=null && !favorites.loading && favorites.readError==null && !favorites.undoInFlight,
                        onFavorite=if(favorites!=null) ({onFavorite(entry.sign)}) else null)
                }
            }
            favorites?.let { FavoriteRemovalFeedback(it, onRetryFavoriteDelete) }
            val noticeLabel=when(state.notice) {
                HistoryNotice.Cleared->R.string.history_cleared
                HistoryNotice.UndoUnavailable->R.string.history_undo_unavailable
                HistoryNotice.AlreadyActive->R.string.history_already_active
                else->null
            }
            noticeLabel?.let {
                Text(stringResource(it),modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp)
                    .semantics { liveRegion=LiveRegionMode.Polite })
            }
            if(state.undoToken!=null) RemovalUndoSnackbar(stringResource(R.string.message_deleted), "history",
                !state.undoInFlight && !state.clearInFlight && state.busyIds.isEmpty(), onUndo)
            TextButton(onClick=onClear,enabled=state.clearCount>0 && !state.clearInFlight,
                modifier=Modifier.fillMaxWidth().padding(top=8.dp,bottom=if(compact) 12.dp else 28.dp).heightIn(min=48.dp).testTag("clear-history-button"),
                colors=ButtonDefaults.textButtonColors(contentColor=ToastChrome.Coral)) {
                Icon(painterResource(R.drawable.ic_delete_outline),null,Modifier.size(25.dp)); Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.clear_history),fontSize=16.sp)
            }
        }
    }
    if(state.clearDialogVisible) ClearHistoryDialog(state.clearCount,state.clearInFlight,state.error,onCancelClear,onConfirmClear)
}

@Composable
internal fun SavedSignRow(id:String,sign:SignSnapshot,timestamp:Long,themeLabel:String,enabled:Boolean,onRestore:()->Unit,onDelete:()->Unit,
                         tagPrefix:String="history",removeLabel:String?=null,favoriteSaved:Boolean=false,favoriteBusy:Boolean=false,
                         favoriteAvailable:Boolean=true,onFavorite:(()->Unit)?=null) {
    val restoreLabel=stringResource(R.string.restore_saved_message,sign.message)
    val deleteLabel=removeLabel ?: stringResource(R.string.delete_saved_message,sign.message)
    val fullDate=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(timestamp))
    val date=SimpleDateFormat("d MMM · HH:mm",Locale.getDefault()).format(Date(timestamp))
    val large=LocalDensity.current.fontScale>1.3f
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min=56.dp).clickable(enabled=enabled,role=Role.Button,onClickLabel=restoreLabel,onClick=onRestore)
            .testTag("$tagPrefix-restore-$id").semantics(mergeDescendants=true) { contentDescription=restoreLabel },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            HistoryThemeThumbnail(sign,Modifier.size(if(large) 64.dp else 80.dp,if(large) 42.dp else 48.dp)
                .clip(RoundedCornerShape(4.dp)).border(1.dp,ToastChrome.Outline,RoundedCornerShape(4.dp)).testTag("$tagPrefix-thumbnail-$id"))
            Column(Modifier.weight(1f).padding(end=8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(themeLabel,fontSize=14.sp,lineHeight=20.sp,color=ToastChrome.Secondary)
                Text(date,fontSize=13.sp,lineHeight=19.sp,color=ToastChrome.Secondary,modifier=Modifier.semantics {contentDescription=fullDate})
            }
        }
        if(onFavorite!=null) {
            val favoriteLabel=stringResource(if(favoriteSaved) R.string.favorite_remove_accessibility else R.string.favorite_add_accessibility,sign.message)
            val favoriteState=stringResource(if(favoriteBusy && favoriteSaved) R.string.favorite_removing else if(favoriteBusy) R.string.favorite_saving else if(favoriteSaved) R.string.favorite_saved else R.string.save_favorite)
            IconButton(onClick=onFavorite,enabled=enabled && favoriteAvailable && !favoriteBusy,
                modifier=Modifier.size(48.dp).testTag("history-favorite-$id").semantics { stateDescription=favoriteState }) {
                Icon(painterResource(if(favoriteSaved) R.drawable.ic_star_filled else R.drawable.ic_star_outline),favoriteLabel,Modifier.size(25.dp),
                    tint=if(favoriteSaved) ToastChrome.Text else ToastChrome.Secondary)
            }
        }
        VerticalDivider(Modifier.fillMaxHeight(),color=ToastChrome.Divider)
        IconButton(onClick=onDelete,enabled=enabled,modifier=Modifier.size(48.dp).testTag(if(tagPrefix=="favorites") "favorites-remove-$id" else "history-delete-$id")) {
            Icon(painterResource(R.drawable.ic_delete_outline),deleteLabel,Modifier.size(26.dp),tint=ToastChrome.Secondary)
        }
    }
    HorizontalDivider(color=ToastChrome.Divider)
}

