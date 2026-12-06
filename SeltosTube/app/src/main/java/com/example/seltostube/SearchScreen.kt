package com.example.seltostube

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template

/**
 * Typing on the car screen with Android Auto's own keyboard.
 * Android Auto only shows the keyboard while parked; recent searches are always listed.
 */
class SearchScreen(carContext: CarContext) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val service = CarBrowser.lastService
        val items = ItemList.Builder()
        val recent = History.searches(carContext).take(BrowseScreen.listLimit(carContext))
        recent.forEach { q ->
            items.addItem(Row.Builder().setTitle(q).setOnClickListener { submit(q) }.build())
        }
        if (recent.isEmpty()) items.setNoItemsMessage("Type a search and press the search key")

        return SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchSubmitted(searchText: String) = submit(searchText)
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint("Search ${service.label}")
            .setShowKeyboardByDefault(true)
            .setItemList(items.build())
            .build()
    }

    private fun submit(text: String) {
        if (text.isBlank()) return
        History.addSearch(carContext, text)
        CarBrowser.open(text)
        screenManager.popToRoot()
    }
}
