package com.example.blemeshemergency

import retrofit2.http.Body
import retrofit2.http.POST

interface WeatherApiService {

    @POST("api/v1/predict")
    suspend fun getDisasterPrediction(
        @Body body: WeatherRequest
    ): WeatherResponse
}
