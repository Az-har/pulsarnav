package com.pulsarnav.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.pulsarnav.app.databinding.ItemFuelBinding
import com.pulsarnav.app.maintenance.FuelEntry
import com.pulsarnav.app.maintenance.FuelFillType
import java.util.Locale

class FuelListAdapter(
    private var theme: CockpitTheme,
    private var currencySymbol: String,
    private val onEntryClick: (FuelEntry) -> Unit
) : ListAdapter<FuelEntry, FuelListAdapter.FuelViewHolder>(DiffCallback) {

    fun updateStyle(newTheme: CockpitTheme, newCurrencySymbol: String) {
        theme = newTheme
        currencySymbol = newCurrencySymbol
        notifyItemRangeChanged(0, itemCount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FuelViewHolder {
        val binding = ItemFuelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return FuelViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FuelViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FuelViewHolder(
        private val binding: ItemFuelBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: FuelEntry) {
            binding.root.apply {
                setCardBackgroundColor(theme.cardColor)
                strokeColor = theme.cardBorderColor
                isClickable = true
                isFocusable = true
                setOnClickListener { onEntryClick(entry) }
            }
            binding.tvFuelDate.text = entry.formattedDate
            binding.tvFuelDate.setTextColor(theme.textPrimaryColor)
            val fill = entry.effectiveFillType()
            binding.tvFuelFillTag.text = "• ${fill.displayLabel}"
            binding.tvFuelFillTag.setTextColor(
                if (fill == FuelFillType.PARTIAL) theme.textTertiaryColor else theme.accentColor
            )
            val effRate = entry.effectivePricePerLiter()
            val rateSuffix = if (effRate > 0.0) {
                String.format(Locale.US, " @ %s%.1f/L", currencySymbol, effRate)
            } else {
                ""
            }
            binding.tvFuelOdo.text = String.format(
                Locale.US,
                "Odo: %.1f km • %.2f L%s",
                entry.odometerKm,
                entry.liters,
                rateSuffix
            )
            binding.tvFuelOdo.setTextColor(theme.textSecondaryColor)
            binding.tvFuelCost.text = String.format(Locale.US, "%s%.0f", currencySymbol, entry.totalCostInr)
            binding.tvFuelCost.setTextColor(theme.accentColor)

            val kmpl = entry.calculatedKmpl
            if (kmpl != null) {
                val prefix = if (fill == FuelFillType.PARTIAL) "~" else ""
                binding.tvFuelMileage.text = String.format(Locale.US, "%s%.1f km/l", prefix, kmpl)
                binding.tvFuelMileage.visibility = View.VISIBLE
            } else {
                binding.tvFuelMileage.visibility = View.GONE
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<FuelEntry>() {
        override fun areItemsTheSame(oldItem: FuelEntry, newItem: FuelEntry): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: FuelEntry, newItem: FuelEntry): Boolean =
            oldItem == newItem
    }
}
