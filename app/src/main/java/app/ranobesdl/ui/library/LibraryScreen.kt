package app.ranobesdl.ui.library

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.data.db.LibraryBookEntity
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.EmptyStateCard
import app.ranobesdl.ui.components.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    epubStorage: EpubStorage,
    onNavigateToDownloads: () -> Unit,
    onGoHome: () -> Unit,
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val checkingId by viewModel.checkingBookId.collectAsStateWithLifecycle()
    val updateEvent by viewModel.updateEvent.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var pendingDeleteBook by remember { mutableStateOf<LibraryBookEntity?>(null) }
    var pendingChallengeBook by remember { mutableStateOf<LibraryBookEntity?>(null) }

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val book = pendingChallengeBook
        pendingChallengeBook = null
        if (result.resultCode == Activity.RESULT_OK && book != null) {
            viewModel.checkForNewChapters(book)
        }
    }

    val noReaderText = stringResource(R.string.library_no_reader)
    val fileMissingText = stringResource(R.string.library_file_missing)
    val shareChooserTitle = stringResource(R.string.library_share_chooser)
    val noInternetText = stringResource(R.string.error_no_internet)
    val downloadNewText = stringResource(R.string.library_download_new)

    LaunchedEffect(updateEvent) {
        val event = updateEvent ?: return@LaunchedEffect
        viewModel.consumeUpdateEvent()
        when (event) {
            is UpdateCheckEvent.UpToDate -> {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.library_up_to_date, event.bookTitle, event.totalChapters)
                )
            }
            is UpdateCheckEvent.NewChaptersFound -> {
                val res = snackbarHostState.showSnackbar(
                    message = context.getString(
                        R.string.library_new_chapters_found,
                        event.newCount,
                        event.book.title,
                        event.fromChapter,
                        event.toChapter,
                    ),
                    actionLabel = downloadNewText,
                    duration = SnackbarDuration.Long,
                )
                if (res == SnackbarResult.ActionPerformed) {
                    viewModel.downloadNewChapters(event.book, event.fromChapter, event.toChapter)
                    onNavigateToDownloads()
                }
            }
            is UpdateCheckEvent.ChallengeNeeded -> {
                pendingChallengeBook = event.book
                captchaLauncher.launch(CaptchaActivity.createIntent(context, event.url))
            }
            UpdateCheckEvent.NoInternet -> {
                snackbarHostState.showSnackbar(noInternetText)
            }
            is UpdateCheckEvent.Failed -> {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.library_check_failed, event.message)
                )
            }
        }
    }

    fun openBook(book: LibraryBookEntity) {
        if (!viewModel.epubExists(book.fileUri)) {
            scope.launch { snackbarHostState.showSnackbar(fileMissingText) }
            return
        }
        try {
            context.startActivity(epubStorage.createOpenIntent(book.fileUri))
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar(noReaderText) }
        }
    }

    fun shareBook(book: LibraryBookEntity) {
        if (!viewModel.epubExists(book.fileUri)) {
            scope.launch { snackbarHostState.showSnackbar(fileMissingText) }
            return
        }
        val intent = Intent.createChooser(
            epubStorage.createShareIntent(book.fileUri, book.title),
            shareChooserTitle,
        )
        context.startActivity(intent)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (books.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyStateCard(
                    icon = Icons.Rounded.AutoStories,
                    title = stringResource(R.string.library_empty_title),
                    body = stringResource(R.string.library_empty_body),
                    actionLabel = stringResource(R.string.downloads_go_home),
                    onAction = onGoHome,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    LibraryBookCard(
                        book = book,
                        isCheckingUpdates = checkingId == book.id,
                        onOpen = { openBook(book) },
                        onShare = { shareBook(book) },
                        onCheckUpdates = { viewModel.checkForNewChapters(book) },
                        onDelete = { pendingDeleteBook = book },
                    )
                }
            }
        }
    }

    val deleteTarget = pendingDeleteBook
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteBook = null },
            title = { Text(stringResource(R.string.library_delete_title)) },
            text = { Text(stringResource(R.string.library_delete_body, deleteTarget.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(deleteTarget)
                        pendingDeleteBook = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.library_delete_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBook = null }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
        )
    }
}

@Composable
private fun LibraryBookCard(
    book: LibraryBookEntity,
    isCheckingUpdates: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                BookCoverImage(
                    title = book.title,
                    coverUrl = book.coverUrl,
                    localPath = book.localCoverPath,
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 12.dp,
                )
                if (isCheckingUpdates) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(12.dp)
                                .size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.downloads_range_badge, book.fromChapter, book.toChapter) +
                            " · " + formatFileSize(book.fileSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.library_more_options, book.title),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_open)) },
                            leadingIcon = { Icon(Icons.Rounded.MenuBook, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpen()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_check_updates)) },
                            leadingIcon = { Icon(Icons.Rounded.Update, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onCheckUpdates()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.library_delete),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}
