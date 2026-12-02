package com.bakir.makhzan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.bakir.makhzan.ui.MakhzanApp

class MainActivity : ComponentActivity() {
    private val vm: MakhzanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MakhzanApp(vm) }
    }
}
