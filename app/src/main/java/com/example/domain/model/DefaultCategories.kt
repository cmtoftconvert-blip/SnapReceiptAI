package com.example.domain.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

object DefaultCategories {
    val all: List<Category> = listOf(
        Category("groceries", "Groceries", "local_grocery_store", 0xFF16856B, true),
        Category("dining", "Dining", "restaurant", 0xFFD97706, true),
        Category("fuel", "Fuel", "local_gas_station", 0xFF2563EB, true),
        Category("transportation", "Transportation", "directions_car", 0xFF4F46E5, true),
        Category("shopping", "Shopping", "shopping_bag", 0xFF9333EA, true),
        Category("household", "Household", "home", 0xFF0D9488, true),
        Category("health", "Health & Personal Care", "medical_services", 0xFFDC2626, true),
        Category("entertainment", "Entertainment", "movie", 0xFFDB2777, true),
        Category("utilities", "Bills & Utilities", "receipt_long", 0xFF17263D, true),
        Category("education", "Education", "school", 0xFF0284C7, true),
        Category("travel", "Travel", "flight", 0xFF7C3AED, true),
        Category("other", "Other", "category", 0xFF697586, true)
    )

    fun byId(id: String?): Category =
        all.firstOrNull { it.id == id } ?: all.last()

    fun iconFor(iconName: String): ImageVector = when (iconName) {
        "local_grocery_store" -> Icons.Outlined.LocalGroceryStore
        "restaurant" -> Icons.Outlined.Restaurant
        "local_gas_station" -> Icons.Outlined.LocalGasStation
        "directions_car" -> Icons.Outlined.DirectionsCar
        "shopping_bag" -> Icons.Outlined.ShoppingBag
        "home" -> Icons.Outlined.Home
        "medical_services" -> Icons.Outlined.MedicalServices
        "movie" -> Icons.Outlined.Movie
        "receipt_long" -> Icons.Outlined.ReceiptLong
        "school" -> Icons.Outlined.School
        "flight" -> Icons.Outlined.Flight
        else -> Icons.Outlined.Category
    }

    fun colorFor(category: Category): Color = Color(category.colorHex)
}
