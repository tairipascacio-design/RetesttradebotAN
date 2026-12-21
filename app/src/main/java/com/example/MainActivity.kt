package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.ApexPerpsApp
import com.example.ui.ApexPerpsViewModel
import com.example.ui.theme.ApexPerpsTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ApexPerpsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            ApexPerpsTheme {
                ApexPerpsApp(viewModel = viewModel)
            }
        }
    }
}
