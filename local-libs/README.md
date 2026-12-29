# `local-libs/` (Optional Local-Only Classpath)

Thư mục này dùng để đặt các file `.jar` thương mại hoặc chỉ dùng cục bộ (ví dụ: `target.jar` / ItemsAdder) phục vụ kiểm tra reflection bridge và unit test cục bộ.

> **Quan trọng:** Toàn bộ file `*.jar` trong thư mục này đều bị `.gitignore` bỏ qua. **Tuyệt đối không commit** hoặc đóng gói (shade) các file JAR thương mại vào Git hay vào bản release.

## Cách dùng

1. Đặt file `.jar` tùy chọn (ví dụ `target.jar`) vào `local-libs/`.
2. Kiểm tra danh sách JAR được gắn tự động vào `compileClasspath` và `testCompileClasspath`:
   ```bash
   ./gradlew :paper:printLocalClasspath
   ```
3. Hoặc trỏ sang thư mục khác bằng property / biến môi trường:
   ```bash
   ./gradlew clean check -PlocalLibsDir=/path/to/jars
   # hoặc
   MYTHICASSETS_LOCAL_LIBS=/path/to/jars ./gradlew clean check
   ```

Khi thư mục trống (ví dụ trên GitHub Actions CI), project vẫn biên dịch, test và build release bình thường.
