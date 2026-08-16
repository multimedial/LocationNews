package com.example.demohub

import retrofit2.http.GET

interface ApiService {
    @GET("api/demos") // Der Pfad zu deinen Demo-Daten
    suspend fun getDemos(): List<DemoEvent>
}