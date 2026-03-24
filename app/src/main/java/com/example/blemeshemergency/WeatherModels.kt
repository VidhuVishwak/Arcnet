package com.example.blemeshemergency

import com.google.gson.annotations.SerializedName

data class WeatherRequest(
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double
)

data class LocationInfo(
    @SerializedName("latitude") val latitude: Double?,
    @SerializedName("longitude") val longitude: Double?
)

data class RiskInfo(
    @SerializedName("level") val level: String?,
    @SerializedName("score") val score: Double?,
    @SerializedName("color") val color: String?
)

data class WeatherResponse(
    @SerializedName("location") val location: LocationInfo?,
    @SerializedName("combined_risk") val combinedRisk: RiskInfo?,
    @SerializedName("flood_risk") val floodRisk: RiskInfo?,
    @SerializedName("cyclone_risk") val cycloneRisk: RiskInfo?,
    @SerializedName("recommendations") val recommendations: List<String>?
)
