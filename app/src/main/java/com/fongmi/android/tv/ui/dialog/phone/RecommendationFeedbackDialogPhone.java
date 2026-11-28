package com.fongmi.android.tv.ui.dialog.phone;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogRecommendationFeedbackPhoneBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.service.RecommendationFeedbackStore;
import com.fongmi.android.tv.theme.WebHtvAlertDialogBuilder;
import com.fongmi.android.tv.ui.adapter.phone.RecommendationFeedbackAdapterPhone;
import com.fongmi.android.tv.utils.Notify;

public class RecommendationFeedbackDialogPhone implements RecommendationFeedbackAdapterPhone.OnClickListener {

    private final DialogRecommendationFeedbackPhoneBinding binding;
    private final RecommendationFeedbackAdapterPhone adapter;
    private final AlertDialog dialog;
    private Runnable onChanged;

    public static RecommendationFeedbackDialogPhone create(FragmentActivity activity) {
        return new RecommendationFeedbackDialogPhone(activity);
    }

    private RecommendationFeedbackDialogPhone(FragmentActivity activity) {
        binding = DialogRecommendationFeedbackPhoneBinding.inflate(LayoutInflater.from(activity));
        adapter = new RecommendationFeedbackAdapterPhone(this);
        binding.recycler.setLayoutManager(new LinearLayoutManager(activity));
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        dialog = new WebHtvAlertDialogBuilder(activity)
                .setTitle(R.string.recommendation_feedback_title)
                .setView(binding.getRoot())
                .setNegativeButton(R.string.detail_close, null)
                .setPositiveButton(R.string.recommendation_feedback_restore_all, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            Button restoreAll = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            restoreAll.setOnClickListener(view -> clearAll());
            renderState();
        });
    }

    public RecommendationFeedbackDialogPhone onChanged(Runnable onChanged) {
        this.onChanged = onChanged;
        return this;
    }

    public void show() {
        adapter.reload();
        renderState();
        dialog.show();
    }

    @Override
    public void onItemClick(RecommendationFeedbackStore.Entry item) {
        if (!RecommendationFeedbackStore.remove(item)) return;
        adapter.reload();
        renderState();
        notifyChanged();
        Notify.show(R.string.recommendation_feedback_restored);
    }

    private void clearAll() {
        if (RecommendationFeedbackStore.clear() == 0) return;
        adapter.reload();
        renderState();
        notifyChanged();
        Notify.show(R.string.recommendation_feedback_restored_all);
    }

    private void renderState() {
        boolean empty = adapter.getItemCount() == 0;
        binding.recycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.empty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!dialog.isShowing()) return;
        Button restoreAll = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (restoreAll != null) restoreAll.setEnabled(!empty);
    }

    private void notifyChanged() {
        RefreshEvent.history();
        if (onChanged != null) onChanged.run();
    }
}
