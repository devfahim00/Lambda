package com.devfahim00.lambda

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.devfahim00.lambda.ui.AppViewModel
import com.devfahim00.lambda.ui.LambdaApp
import com.devfahim00.lambda.ui.LambdaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LambdaTheme {
                val vm: AppViewModel = viewModel()
                LambdaApp(vm)
            }
        }
    }
}
