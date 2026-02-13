package com.example.cer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cer.data.AppDatabase
import com.example.cer.data.ChatMessage
import com.example.cer.data.ChatRepository
import com.example.cer.data.ChatSession
import com.example.cer.ui.ChatViewModel
import com.example.cer.ui.ChatViewModelFactory
import com.example.cer.ui.theme.CeRTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat // Formatting
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val llamaService = LlamaService()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Init DB and Repo
        val database = AppDatabase.getDatabase(this)
        val repository = ChatRepository(database.chatDao())
        val viewModelFactory = ChatViewModelFactory(repository, llamaService)

        setContent {
            CeRTheme {
                // Get ViewModel
                val viewModel: ChatViewModel = viewModel(factory = viewModelFactory)
                MainScreen(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: ChatViewModel) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    
    // UI State
    val chatSessions by viewModel.allSessions.collectAsState(initial = emptyList())
    val currentSessionId by viewModel.currentSessionId.collectAsState()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(Modifier.height(12.dp))
                NavigationDrawerItem(
                    label = { Text("New Chat") },
                    selected = false,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    onClick = {
                        viewModel.startNewChat()
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                Divider(modifier = Modifier.padding(vertical = 8.dp))
                
                Text(
                    "History", 
                    modifier = Modifier.padding(start = 28.dp, bottom = 12.dp), 
                    style = MaterialTheme.typography.titleSmall
                )

                LazyColumn {
                    items(chatSessions) { session ->
                        NavigationDrawerItem(
                            label = { Text(session.title) },
                            selected = session.id == currentSessionId,
                            onClick = {
                                viewModel.selectSession(session)
                                scope.launch { drawerState.close() }
                            },
                            badge = {
                                IconButton(onClick = { viewModel.deleteSession(session) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }
                }
            }
        }
    ) {
        ChatContent(viewModel, onOpenDrawer = { scope.launch { drawerState.open() } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatContent(viewModel: ChatViewModel, onOpenDrawer: () -> Unit) {
    var prompt by remember { mutableStateOf("") }
    
    val messages by viewModel.messages.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isModelLoaded by viewModel.isModelLoaded.collectAsState()
    val listState = rememberLazyListState()

    // Auto-load model on first launch
    LaunchedEffect(Unit) {
        if (!isModelLoaded) {
            viewModel.loadModel(
                "/data/local/tmp/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
                "/data/local/tmp/TinyLlama-1.1B-Chat-v1.0.Q4_K_M.gguf"
            )
        }
    }
    
    // Auto-scroll
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Llama Chat") },
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Type a message...") },
                    maxLines = 3,
                    enabled = isModelLoaded && !isLoading
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (prompt.isNotBlank()) {
                            // If no session, create one first?
                            // Or ViewModel handles it. Let's make sure ViewModel handles "No Session" state by creating one on fly
                            if (viewModel.currentSessionId.value == null) {
                                viewModel.startNewChat() // Async race condition potential, but for now ok
                                // In real app, startNewChat should return Job or we wait
                            }
                            viewModel.sendMessage(prompt)
                            prompt = ""
                        }
                    },
                    enabled = isModelLoaded && !isLoading
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        }
    ) { paddingValues ->
        if (messages.isEmpty() && viewModel.currentSessionId.value == null) {
            Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                Text("Start a new chat or select from history", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp)
            ) {
                items(messages) { message ->
                    MessageBubble(message)
                }
            }
        }
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    val bubbleColor = if (message.isUser) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    
    val textColor = if (message.isUser) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    
    val alignment = if (message.isUser) Alignment.CenterEnd else Alignment.CenterStart
    val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment
    ) {
        Surface(
            color = bubbleColor,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = message.content,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = dateFormat.format(Date(message.timestamp)),
                    color = textColor.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}