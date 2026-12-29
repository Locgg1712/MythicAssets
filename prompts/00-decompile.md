# Prompt: Decompile target.jar để làm reference

Dán vào terminal (không phải AI):

```bash
cd /home/antigravity/Locgg1712/MythicAssets
mkdir -p reference/itemsadder-4.0.11

# Option 1: Vineflower (khuyên dùng cho Java 21+)
java -jar tools/vineflower.jar local-libs/target.jar reference/itemsadder-4.0.11/

# Option 2: CFR
# java -jar tools/cfr.jar local-libs/target.jar --outputdir reference/itemsadder-4.0.11/
```

Sau khi decompile xong, kiểm tra:

```bash
find reference/itemsadder-4.0.11 -name '*.java' | wc -l
```

Nếu `< 500` file → decompile lỗi, thử option khác.

Lưu ý: thư mục `reference/` có thể rất lớn (vài trăm MB). Thêm vào `.gitignore`:

```gitignore
reference/
```

Nhưng GIỮ trong máy để AI đọc.
