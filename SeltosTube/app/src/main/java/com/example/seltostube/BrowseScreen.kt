package com.example.seltostube

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template

/**
 * Big, car-style lists: type a search, continue watching, pick a service, recent searches.
 * Android Auto shortens long lists while driving.
 */
class BrowseScreen(carContext: CarContext) : Screen(carContext) {

    companion object {
        /** How many list rows Android Auto allows right now (fewer while driving). */
        fun listLimit(carContext: CarContext): Int = try {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        } catch (_: Exception) {
            6
        }
    }

    override fun onGetTemplate(): Template {
        val service = CarBrowser.lastService
        var left = listLimit(carContext)
        val template = ListTemplate.Builder()
            .setTitle("SeltosTube")
            .setHeaderAction(Action.BACK)

        fun section(title: String, rows: List<Row>, max: Int = Int.MAX_VALUE) {
            val shown = rows.take(minOf(max, left))
            if (shown.isEmpty()) return
            left -= shown.size
            val list = ItemList.Builder().apply { shown.forEach { addItem(it) } }.build()
            template.addSectionedList(SectionedItemList.create(list, title))
        }

        section("Search", listOf(
            row("Type a search", "${service.label} · car keyboard, when parked") {
                screenManager.push(SearchScreen(carContext))
            }
        ))
        section("Continue watching", History.watched(carContext).map { w ->
            row(w.title, Service.of(w.url)?.label) { openAndClose(w.url) }
        }, max = 3)
        section("Apps", Service.entries.map { s ->
            row(s.label, null) { openAndClose(s.home) }
        })
        section("Recent searches", History.searches(carContext).map { q ->
            row(q, "Search ${service.label}") {
                CarBrowser.open(q)
                screenManager.pop()
            }
        }, max = 3)

        return template.build()
    }

    private fun openAndClose(url: String) {
        CarBrowser.go(url)
        screenManager.pop()
    }

    private fun row(title: String, text: String?, onClick: () -> Unit): Row =
        Row.Builder()
            .setTitle(title)
            .apply { if (text != null) addText(text) }
            .setOnClickListener(onClick)
            .build()
}
