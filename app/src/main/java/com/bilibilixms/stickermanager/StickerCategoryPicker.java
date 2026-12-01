package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class StickerCategoryPicker {
    private StickerCategoryPicker() {}

    static AlertDialog create(Activity activity, String title, List<LibraryCategory> categories,
            Predicate<LibraryCategory> initiallyChecked, Consumer<List<LibraryCategory>> save) {
        List<LibraryCategory> choices = new ArrayList<>();
        for (LibraryCategory category : categories) {
            if (!category.isOther()) {
                choices.add(category);
            }
        }
        String[] titles = new String[choices.size()];
        boolean[] checked = new boolean[choices.size()];
        for (int index = 0; index < choices.size(); index++) {
            LibraryCategory category = choices.get(index);
            titles[index] = category.title;
            checked[index] = initiallyChecked.test(category);
        }

        int limit = LibraryCategory.MAX_PER_STICKER;
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle(title + "（最多 " + limit + " 个）")
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (ignored, which) -> {
                    List<LibraryCategory> selected = new ArrayList<>();
                    for (int index = 0; index < choices.size(); index++) {
                        if (checked[index]) {
                            selected.add(choices.get(index));
                        }
                    }
                    save.accept(selected);
                });
        if (choices.isEmpty()) {
            dialog.setMessage("请先在「分类管理」新增分类。");
        } else {
            dialog.setMultiChoiceItems(titles, checked, (picker, index, selected) -> {
                checked[index] = selected;
                if (selected && countChecked(checked) > limit) {
                    checked[index] = false;
                    ((AlertDialog) picker).getListView().setItemChecked(index, false);
                    Toast.makeText(activity, "每张表情最多选择 " + limit + " 个分类", Toast.LENGTH_SHORT).show();
                }
            });
        }
        return dialog.create();
    }

    private static int countChecked(boolean[] checked) {
        int count = 0;
        for (boolean selected : checked) {
            if (selected) {
                count++;
            }
        }
        return count;
    }
}
