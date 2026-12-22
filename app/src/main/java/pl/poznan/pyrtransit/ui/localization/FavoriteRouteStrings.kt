package pl.poznan.pyrtransit.ui.localization

val AppStrings.favoriteRoutesTitle: String
    get() = when (localeTag) {
        "ru" -> "Избранные маршруты"
        "uk" -> "Обрані маршрути"
        "pl" -> "Ulubione trasy"
        "de" -> "Lieblingsrouten"
        else -> "Favorite routes"
    }

val AppStrings.addFavoriteRoute: String
    get() = when (localeTag) {
        "ru" -> "Добавить маршрут в избранное"
        "uk" -> "Додати маршрут до обраного"
        "pl" -> "Dodaj trasę do ulubionych"
        "de" -> "Route zu Favoriten hinzufügen"
        else -> "Add route to favorites"
    }

val AppStrings.removeFavoriteRoute: String
    get() = when (localeTag) {
        "ru" -> "Убрать маршрут из избранного"
        "uk" -> "Вилучити маршрут з обраного"
        "pl" -> "Usuń trasę z ulubionych"
        "de" -> "Route aus Favoriten entfernen"
        else -> "Remove route from favorites"
    }
