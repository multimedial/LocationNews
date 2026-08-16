package com.example.demohub

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.State
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

class DemoViewModel : ViewModel() {

    private val _demoList = mutableStateOf<List<DemoEvent>>(emptyList())
    val demoList: State<List<DemoEvent>> = _demoList

    private val _isLoading = mutableStateOf(true)
    val isLoading: State<Boolean> = _isLoading

    init {
        fetchDemos()
    }

    private fun fetchDemos() {
        viewModelScope.launch {
            try {
                // Versucht, die Daten vom Server abzurufen
                val demos = RetrofitClient.apiService.getDemos()
                _demoList.value = demos
            } catch (e: Exception) {
                // Bei einem Fehler wird hier z.B. das Log geschrieben
                e.printStackTrace()
            } finally {
                _isLoading.value = false
            }
        }
    }
}