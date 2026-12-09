# Secure Space

แอป Android แนว Secure Folder ที่แยก **workspace** ออกจากโปรไฟล์หลักด้วย **Android Work Profile** (แอปเป็น Profile Owner / DPC)
เป้าหมายคือพื้นที่ทดสอบแอปเสี่ยงโดยไม่ให้ไปปนกับโปรไฟล์หลัก — เป็นต้นแบบส่วนตัว เขียนด้วย Kotlin + Jetpack Compose

> **ข้อจำกัดสำคัญ:** นี่เป็นการแยกระดับแอปและข้อมูล **ไม่ใช่ sandbox ระดับ kernel** ไม่กัน exploit
> มัลแวร์จริงควรทดสอบบน emulator หรือเครื่องแยก

## ฟีเจอร์

- **สร้าง/จัดการ workspace** — provisioning แบบ managed profile, ลบ workspace พร้อมข้อมูล
- **กฎความปลอดภัย** (เปิด/ปิดได้ทีละข้อ)
  - ห้ามจับภาพหน้าจอ, ห้าม copy-paste ข้ามโปรไฟล์, ห้ามแชร์ไฟล์เข้า workspace, ห้ามติดตั้งแอปนอก Store
  - ปิดกล้อง / ปิดไมโครโฟน (ค่าเริ่มต้นปิดใช้ ตั้งเองได้)
- **ล็อกแยก** — ตั้งล็อกของ workspace แยกจากเครื่อง เลือกระดับขั้นต่ำ (กลาง/สูง) และล้างข้อบังคับได้
- **ล็อกและปิดให้จบ** — คืนกฎนำเข้า หยุดทุกแอปใน workspace (suspend แล้วคืน + kill process) ล็อก แล้วปิดแอปเอง
- **โหมดทดสอบแอปเสี่ยง** — ปฏิเสธสิทธิ์อันตรายอัตโนมัติ (`AUTO_DENY`) บังคับกฎหลัก และตัดเน็ตทั้งหมดด้วย VPN lockdown (blackhole VPN)
- **โหมดนำเข้าไฟล์** — เปิดช่องนำเข้าชั่วคราว 15 นาที (ปลดกฎแชร์เข้า/ติดตั้งนอก Store แล้วคืนอัตโนมัติด้วย `AlarmManager`)
  - นำเข้าไฟล์/โฟลเดอร์ทุกชนิดไปที่ `Download/SecureSpaceImport` ใน workspace โดยคงโครงสร้างโฟลเดอร์
  - ส่งจากฝั่งส่วนตัวผ่านแท็บ Work ในหน้าต่างแชร์ (Android ไม่ให้ workspace เลือกโฟลเดอร์ส่วนตัวตรง ๆ)
  - ติดตั้ง APK ที่นำเข้ามาใน workspace ได้ (ขอสิทธิ์ "ติดตั้งแอปไม่รู้จัก" ครั้งแรก)
- **จัดการแอปใน workspace** — เปิดใช้แอประบบที่แนะนำ, ซ่อน/แสดงแอป

## ข้อกำหนด

- Android 10 ขึ้นไป (`minSdk 29`, `compileSdk 36`) และเครื่องที่รองรับ managed profile
- Android Studio (JDK ที่มากับ IDE) — Gradle wrapper 9.6, AGP 9.5, Kotlin 2.2
- แต่ละเครื่องมี managed profile ได้ **1 โปรไฟล์ต่อผู้ใช้** ถ้ามีแอปอื่น (เช่น Intune) ใช้ช่องนี้อยู่ จะสร้างซ้อนไม่ได้

## Build และติดตั้ง

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

เปิดแอปแล้วกด "สร้าง Workspace" ระบบจะพาทำ provisioning ต่อ จากนั้นเปิดหน้าจัดการ Workspace จากไอคอนกระเป๋า

## โครงสร้างโค้ด

`app/src/main/java/com/siwanonts/securespace/`

| ไฟล์ | หน้าที่ |
|---|---|
| `SecureAdminReceiver.kt`, `Provisioning.kt` | Device admin receiver และหน้า provisioning |
| `Policy.kt` | กฎความปลอดภัย, ล็อก, จัดการแอป, `shutDown` |
| `TestMode.kt` | โหมดทดสอบแอปเสี่ยง + `BlackholeVpnService` |
| `ImportMode.kt`, `ReceiveActivity.kt`, `ImportUi.kt` | โหมดนำเข้าไฟล์ ฝั่งรับ/ฝั่งส่ง และ UI |
| `MainActivity.kt` | หน้าจอส่วนตัวและหน้า Workspace |

## หมายเหตุ

- ทดสอบจริงบน Pixel 9a; ปุ่มลบ workspace ไม่ได้ทดสอบเพราะเป็นการลบถาวร
- การตัดเน็ตตรวจจากค่า config ของ VPN lockdown ยังไม่ได้ทดสอบกับแอปอันตรายจริง
- ธีมสีน้ำเงิน/เหลือง/เขียว/แดงกำหนดไว้ใน `MainActivity.kt`
