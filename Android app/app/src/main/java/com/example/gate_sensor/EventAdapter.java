package com.example.gate_sensor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.gate_sensor.databinding.ItemEventBinding;

public class EventAdapter extends ListAdapter<GateEvent, EventAdapter.ViewHolder> {
    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemEventBinding binding;
        ViewHolder(ItemEventBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final DiffUtil.ItemCallback<GateEvent> DIFF = new DiffUtil.ItemCallback<GateEvent>() {
        @Override
        public boolean areItemsTheSame(@NonNull GateEvent oldItem, @NonNull GateEvent newItem) {
            return oldItem.getTs() == newItem.getTs();
        }

        @Override
        public boolean areContentsTheSame(@NonNull GateEvent oldItem, @NonNull GateEvent newItem) {
            return oldItem.getState().equals(newItem.getState());
        }
    };

    EventAdapter() {
        super(DIFF);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        ItemEventBinding binding = ItemEventBinding.inflate(inflater, parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        GateEvent item = getItem(position);
        Context context = holder.binding.getRoot().getContext();
        int color = GateUi.stateColor(context, item.getState());

        holder.binding.badge.setText(GateUi.stateLabel(context, item.getState()));
        holder.binding.badge.setTextColor(color);
        holder.binding.badge.setBackgroundTintList(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 40)));

        holder.binding.relativeTime.setText(GateUi.relativeTime(item.getTs()));
        holder.binding.absoluteTime.setText(GateUi.absoluteTime(item.getTs()));
    }



}
