package com.example.drawmap.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.annotation.IdRes
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.example.drawmap.R

class BottomNavBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    // Надуваем разметку (создаём BottomNavigationView программно)
    private val bottomNav: BottomNavigationView = BottomNavigationView(context).apply {
        inflateMenu(R.menu.bottom_nav_menu)
        setBackgroundColor(context.getColor(R.color.navigation_surface))
        elevation = 0f
        itemIconTintList = context.getColorStateList(R.color.navigation_item)
        itemTextColor = context.getColorStateList(R.color.navigation_item)
        itemActiveIndicatorColor = ColorStateList.valueOf(context.getColor(R.color.navigation_selected))
        isItemActiveIndicatorEnabled = true
        itemRippleColor = ColorStateList.valueOf(context.getColor(R.color.navigation_selected))
        labelVisibilityMode = BottomNavigationView.LABEL_VISIBILITY_LABELED
    }

    // Callback для обработки выбора пункта меню
    private var onItemSelected: ((itemId: Int) -> Boolean)? = null

    init {
        addView(bottomNav, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setSelectedItem(@IdRes itemId: Int) {
        bottomNav.selectedItemId = itemId
    }

    fun onItemSelected(listener: (itemId: Int) -> Boolean) {
        onItemSelected = listener
        bottomNav.setOnItemSelectedListener { item ->
            listener(item.itemId)
        }
    }
}
