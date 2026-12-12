package com.jarvis.assistant.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.databinding.FragmentModelsBinding
import com.jarvis.assistant.databinding.ItemModelBinding

class ModelsFragment : Fragment() {

    private var _ui: FragmentModelsBinding? = null
    private val ui get() = _ui!!
    private lateinit var settings: Settings

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _ui = FragmentModelsBinding.inflate(inflater, container, false)
        settings = Settings(requireContext())
        ui.addButton.setOnClickListener { startActivity(Intent(requireContext(), ModelEditActivity::class.java)) }
        ui.fallbackSwitch.isChecked = settings.fallbackEnabled
        ui.fallbackSwitch.setOnCheckedChangeListener { _, v -> settings.fallbackEnabled = v }
        return ui.root
    }

    override fun onResume() {
        super.onResume()
        if (_ui != null) render()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _ui = null
    }

    private fun render() {
        val ctx = requireContext()
        val models = settings.modelsInOrder()
        val primaryId = settings.primaryId
        ui.list.removeAllViews()
        ui.empty.visibility = if (models.isEmpty()) View.VISIBLE else View.GONE
        val paperColors = listOf(R.color.paper_yellow, R.color.paper_pink, R.color.paper_blue, R.color.paper_green)
        for ((index, profile) in models.withIndex()) {
            val row = ItemModelBinding.inflate(layoutInflater, ui.list, true)
            val isPrimary = profile.id == primaryId
            row.name.text = profile.name
            row.name.setTextColor(ctx.color(R.color.paper_ink))
            row.badge.text = profile.name.firstOrNull()?.uppercase() ?: "?"
            row.badge.setTextColor(ctx.color(R.color.accent))
            row.detail.text = "${profile.preset.label} · ${profile.model}"
            row.detail.setTextColor(ctx.color(R.color.paper_muted))
            row.primaryTag.visibility = if (isPrimary) View.VISIBLE else View.GONE
            row.star.setIconResource(if (isPrimary) R.drawable.ic_star else R.drawable.ic_star_outline)
            row.star.iconTint = ColorStateList.valueOf(ctx.color(R.color.paper_ink))
            row.star.contentDescription = getString(if (isPrimary) R.string.primary_model else R.string.make_primary)
            row.card.setCardBackgroundColor(ctx.color(paperColors[index % paperColors.size]))
            row.card.rotation = if (index % 2 == 0) -0.45f else 0.55f
            row.card.strokeColor = ctx.color(if (isPrimary) R.color.accent else R.color.paper_ink)
            row.card.strokeWidth = if (isPrimary) (2 * resources.displayMetrics.density).toInt() else (1 * resources.displayMetrics.density).toInt()
            row.star.setOnClickListener {
                settings.primaryId = profile.id
                render()
            }
            row.card.setOnClickListener {
                startActivity(Intent(ctx, ModelEditActivity::class.java).putExtra(ModelEditActivity.EXTRA_ID, profile.id))
            }
        }
        ui.addButton.text = getString(if (models.isEmpty()) R.string.add_first_model else R.string.add_another_model)
    }
}
