package com.bilibilixms.stickermanager;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

final class StickerAdapter extends ListAdapter<Sticker, StickerAdapter.Tile> {
    private static final Object SELECTION = new Object();
    private static final DiffUtil.ItemCallback<Sticker> DIFF = new DiffUtil.ItemCallback<Sticker>() {
        @Override
        public boolean areItemsTheSame(@NonNull Sticker oldItem, @NonNull Sticker newItem) {
            return oldItem.digest.equals(newItem.digest);
        }

        @Override
        public boolean areContentsTheSame(@NonNull Sticker oldItem, @NonNull Sticker newItem) {
            return oldItem.categoryLabel.equals(newItem.categoryLabel)
                    && oldItem.name.equals(newItem.name)
                    && oldItem.recognizedText.equals(newItem.recognizedText)
                    && oldItem.favorite == newItem.favorite
                    && oldItem.sharedAt == newItem.sharedAt
                    && oldItem.tags.equals(newItem.tags);
        }
    };

    private final ExecutorService images;
    private final Consumer<Sticker> openSticker;
    private final Consumer<Sticker> longPressSticker;
    private Set<String> selected = Collections.emptySet();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getAllocationByteCount();
        }
    };

    StickerAdapter(ExecutorService images, Consumer<Sticker> openSticker, Consumer<Sticker> longPressSticker) {
        super(DIFF);
        this.images = images;
        this.openSticker = openSticker;
        this.longPressSticker = longPressSticker;
    }

    void select(Set<String> digests) {
        if (selected.equals(digests)) {
            return;
        }
        Set<String> previous = selected;
        selected = new HashSet<>(digests);
        List<Sticker> stickers = getCurrentList();
        for (int position = 0; position < stickers.size(); position++) {
            String digest = stickers.get(position).digest;
            if (previous.contains(digest) != selected.contains(digest)) {
                notifyItemChanged(position, SELECTION);
            }
        }
    }

    @NonNull
    @Override
    public Tile onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Tile(parent.getContext());
    }

    @Override
    public void onBindViewHolder(@NonNull Tile tile, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(payload -> payload == SELECTION)) {
            tile.select(selected.contains(getItem(position).digest));
        } else {
            super.onBindViewHolder(tile, position, payloads);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull Tile tile, int position) {
        if (tile.decode != null) {
            tile.decode.cancel(true);
            tile.decode = null;
        }
        Sticker sticker = getItem(position);
        tile.bound = sticker;
        tile.itemView.setOnClickListener(view -> openSticker.accept(sticker));
        tile.itemView.setOnLongClickListener(view -> {
            longPressSticker.accept(sticker);
            return true;
        });
        tile.itemView.setContentDescription(sticker.name + "，" + sticker.categoryLabel
                + (sticker.favorite ? "，已收藏" : ""));
        tile.caption.setText((sticker.favorite ? "★ " : "") + sticker.categoryLabel);
        tile.select(selected.contains(sticker.digest));
        tile.motion.setVisibility(sticker.animated ? View.VISIBLE : View.GONE);
        tile.placeholder.setText("正在加载…");
        tile.placeholder.setVisibility(View.VISIBLE);
        tile.image.setImageDrawable(null);

        Bitmap cached = cache.get(sticker.digest);
        if (cached != null) {
            tile.show(cached);
            return;
        }

        int maxEdge = Math.min(512, Ui.dp(tile.itemView.getContext(), 200));
        tile.decode = images.submit(() -> {
            Bitmap bitmap;
            try {
                bitmap = StickerImages.thumbnail(sticker.file, maxEdge);
            } catch (IOException | RuntimeException error) {
                bitmap = null;
            }
            if (bitmap != null && !Thread.currentThread().isInterrupted()) {
                cache.put(sticker.digest, bitmap);
            }
            Bitmap result = bitmap;
            tile.itemView.post(() -> {
                if (tile.bound == sticker) {
                    tile.show(result);
                }
            });
        });
    }

    @Override
    public void onViewRecycled(@NonNull Tile tile) {
        if (tile.decode != null) {
            tile.decode.cancel(true);
            tile.decode = null;
        }
        tile.bound = null;
        tile.itemView.setOnClickListener(null);
        tile.itemView.setOnLongClickListener(null);
        tile.image.setImageDrawable(null);
    }

    static final class Tile extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView caption;
        final TextView motion;
        final TextView placeholder;
        final TextView checkmark;
        Sticker bound;
        Future<?> decode;

        Tile(Context context) {
            super(Ui.column(context));
            LinearLayout card = (LinearLayout) itemView;
            RecyclerView.LayoutParams outer = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            outer.setMargins(Ui.dp(context, 5), Ui.dp(context, 5), Ui.dp(context, 5), Ui.dp(context, 7));
            card.setLayoutParams(outer);
            card.setBackground(Ui.pressable(context, Ui.SURFACE, 18));
            card.setFocusable(true);
            card.setPadding(Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 1));

            FrameLayout artwork = new FrameLayout(context) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int width = MeasureSpec.getSize(widthMeasureSpec);
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY));
                }
            };
            artwork.setBackground(Ui.surface(context, Ui.PAGE, 13));
            artwork.setClipToOutline(true);
            artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            card.addView(artwork, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int imagePadding = Ui.dp(context, 7);
            image.setPadding(imagePadding, imagePadding, imagePadding, imagePadding);
            artwork.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            placeholder = Ui.text(context, "", 12, Ui.MUTED, false);
            artwork.addView(placeholder, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            checkmark = Ui.text(context, "✓", 16, Ui.ON_PRIMARY, true);
            checkmark.setGravity(Gravity.CENTER);
            checkmark.setBackground(Ui.surface(context, Ui.PRIMARY, 14));
            FrameLayout.LayoutParams checkmarkLayout = new FrameLayout.LayoutParams(
                    Ui.dp(context, 28), Ui.dp(context, 28), Gravity.TOP | Gravity.END);
            checkmarkLayout.topMargin = Ui.dp(context, 6);
            checkmarkLayout.setMarginEnd(Ui.dp(context, 6));
            artwork.addView(checkmark, checkmarkLayout);

            LinearLayout footer = new LinearLayout(context);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setPadding(Ui.dp(context, 7), Ui.dp(context, 5), Ui.dp(context, 7), Ui.dp(context, 5));
            footer.setMinimumHeight(Ui.dp(context, 37));
            footer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            card.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            caption = Ui.text(context, "", 13, Ui.INK, true);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            footer.addView(caption, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            motion = Ui.text(context, "动图", 11, Ui.MUTED, false);
            footer.addView(motion);
        }

        void show(Bitmap bitmap) {
            image.setImageBitmap(bitmap);
            placeholder.setVisibility(bitmap == null ? View.VISIBLE : View.GONE);
            placeholder.setText("无法预览");
        }

        void select(boolean selected) {
            itemView.setSelected(selected);
            checkmark.setVisibility(selected ? View.VISIBLE : View.GONE);
        }
    }
}
