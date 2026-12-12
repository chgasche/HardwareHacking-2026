# Hardware Hacking and Reverse Engineering TE00AS43 Project Work

# Introduction and Initial Idea

The [Flir One Pro](https://www.flir.com/products/flir-one-pro/) is a high-end temperature heat scanner that can be conveniently attached to your smartphone via USB-C. In this project, an Android app is developed in [Android Studio](https://developer.android.com/studio) to access the Flir's heat map and extract the temperature data. The app is then used to measure the maximum temperature of a pocket router to answer the following research question:

> Can the router's temperature be used to deduce how heavy the network traffic is?


![App Screenshot](./images/photo_app.jpg)
![Experiment Setup](./images/experimental_setup.jpg)



# Implementation Overview and Methodology

* The Android app *FlirLogger* was developed using the official [Android Studio Rabbit 3](https://developer.android.com/studio) on a Windows Laptop.
* It has been tested using [Flir One Pro](https://www.flir.com/products/flir-one-pro/) for Android with a USB-C connector.
* The app was successfully deployed on a Samsung Galaxy A18 smartphone.
* The target router is a [Netgear AirCard 790S](https://www.downloads.netgear.com/files/GDC/datasheet/en/AC790.pdf) Mobile Hotspot running on the 2.4 GHz band and accessing the mobile carrier on 4G LTE.


![Flir One Pro](./images/flir.jpg)


## Methodology

In the previous course *Mobile Computing 521046A*, I gained a thorough knowledge of Android app development in the official Android Studio. The code writing is somehow lengthy and tedious. Also, getting access the Flir's official Mobile API was already a battle involving manual approval by an employee 😅. The provided documentation is somehow outdated and uses mainly Java instead of Kotlin. There are limited examples accessible. I got started mainly studying this app:

* <https://github.com/Lindronics/flir_app/blob/master/app/src/main/java/com/lindronics/flirapp/activities/MainActivity.java>
* <https://github.com/Lindronics/flir_app/blob/master/app/src/main/java/com/lindronics/flirapp/camera/CameraHandler.java>

Thereafter, I had a fresh start on an empty project in Android Studio.

### Google AI

I used Google AI to guide me through and help me with implementation errors. I started providing the links above and my empty project. Then extended the functionality step by step. My learning progress is documented in the next section *Implementation Diary*.



# Implementation Diary

In this part, an implementation diary is presented as a step-by-step guide.

## FLIR Mobile SDK for Android
Create an account on FLIR's website. Thereafter, it's necessary to apply for access to the official FLIR Mobile SDK on <https://flir.custhelp.com/app/ask_dev_sdk_registration>,
which includes filling out a form and waiting for manual approval.

Finally, obtain the Mobile SDK files. Particularly, two `aar` files that are required for Android Studio:

* `androidsdk-release.aar` (522 KB)
* `thermalsdk-release.aar` (126'191 KB)

The latter is too big if GitHub, so I will add it to `.gitignore`.

The Javadoc (index.html file) will give some ideas how to import the SDK into Android Studio.


## Android Studio

### Create new project and add dependencies

Create a new project with *an empty activity*. The minimum Android SDK version required by FLIR is Android 13.0 "Tiramisu" (APK 33).

![New Project](./images/new-project.png)

Import the two `.aar` files into a folder `libs` within `apps/`.

In the file `build.gradle.kts`, add dependencies:
```java
implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
implementation(files("libs/androidsdk-release.aar"))
implementation(files("libs/thermalsdk-release.aar"))
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
```
It turns out that `kotlinx-coroutines` will be useful.

#### Permissions

We also need permissions for USB, the camera and OpenGL which can be added into `app/src/main/AndroidManifest.xml`:
```xml
<uses-feature
    android:glEsVersion="0x00030000"
    android:required="true" />
<uses-feature
    android:name="android.hardware.usb.host"
    android:required="true" />
<uses-feature
    android:name="android.hardware.camera"
    android:required="true" />
<uses-permission android:name="android.permission.CAMERA" />
```

Also, within `<activity>` add intent filter for trusted devices:
```xml
<intent-filter>
    <action android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED" />
</intent-filter>
<meta-data
    android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED"
    android:resource="@xml/device_filter" />
```
This will require a file `device_filter.xml` within `app/src/main/res/xml/` (New -> XML -> Values XML File):
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- FLIR Systems Vendor ID (0x09CB = 2507) -->
    <usb-device vendor-id="2507" />
</resources>
```


### Main Activity

After that, it's time to edit the `MainActivity`. As source, I refer to
* <https://github.com/Lindronics/flir_app/blob/master/app/src/main/java/com/lindronics/flirapp/activities/MainActivity.java>
* <https://github.com/Lindronics/flir_app/blob/master/app/src/main/java/com/lindronics/flirapp/camera/CameraHandler.java>

Regarding the UI, there is [`activity_main.xml`](./app/src/main/res/layout/activity_main.xml) in the folder `res/layout`. There, a new `thermalImageView` is created:
```xml
<ImageView
    android:id="@+id/thermalImageView"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:scaleType="fitCenter" />
```
Also, a `MaterialToolbar` can be added to get some stylish App-alike title.

We need a `TextView` where the maximum temperature will be displayed.

### Spark View

To generate a plot underneath the image, let's follow

<https://medium.com/robinhood-engineering/introducing-spark-dc17269b83f6>

and create a [Robinhood Spark](https://github.com/robinhood/spark):

In the file [`build.gradle.kts`](./build.gradle.kts), add dependencies:
```java
implementation("com.robinhood.spark:spark:1.2.0")
```
Click on "Sync now".

Add a `<com.robinhood.spark.SparkView>` to the activity's XML below the `<FrameLayout>`:
```xml
<com.robinhood.spark.SparkView
    android:id="@+id/sparkview"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />
```

#### Modify the [`MainActivity.kt`](./app/src/main/java/com/example/flirlogger/MainActivity.kt):

Add imports
```java
import com.robinhood.spark.SparkAdapter
import com.robinhood.spark.SparkView
```

Add a class building up on the one from the tutorial:
```java
class TempSparkAdapter : SparkAdapter() {

}
```
Finally, add points with `sparkAdapter.addPoint(temp.toFloat())`.

![UI development in Android Studio](./images/ui-xml-development.png)


### Logging

Let's extend the class `TempSparkAdapter` to capture also the timestamp. A `TempLogEntry` consists of the timestamp plus the maximum temperature value.

Then, create a save button with a `setOnClickListener` that interacts with functions `saveCSVLauncher()` accessing `writeCSV()`. When clicked, a dialogue shows up where the file location can be picked. We will also add a button to start/stop the logging using the variable `private var isLogging = false`.

Left to the buttons, place a text field where the interval, in which log entries are captured, can be specified. It ties to the variable `intervalInput = findViewById(R.id.intervalInput)`. Upon update inside the *streamer*, it will be checked whether a log entry is created.


### Image Palette

The image color palette (e.g. `iron`, `rainbow`, `lava`) can be changed in the streamer:
```java
thermalImage.palette = PaletteManager.getDefaultPalettes().firstOrNull {
    it.name.equals("lava", ignoreCase = true)
} ?: PaletteManager.getDefaultPalettes().first()
```
Add this import: `import com.flir.thermalsdk.image.palettes.PaletteManager`

Also, append a dropdown control (aka `Spinner`) to change the palette. For that, a variable is introduced `private var selectedPaletteName = "Iron"` and controlled via a listener.


### App Icon

Following [this tutorial](https://www.youtube.com/watch?v=bJjHgWjiAKw), it's easy to change the app's icon using Android Studio's wizard. Open it by right-clicking on `res` folder -> New -> Image Asset.

![App Icon Wizard](./images/app_icon.png)

## Deployment

When moving from emulation towards real deployment, the communication interface needs to be changed to USB:
```java
//private val comm = CommunicationInterface.EMULATOR
private val comm = CommunicationInterface.USB
```

![Select Device for Build](./images/select-device.png)

To deploy on a real mobile phone:

1. Settings -> About phone. Press the *Build number* 7 times to unlock *Developer options*.
2. Settings -> System > Developer options and turn on *USB debugging*.
3. Connect your phone via USB.
4. In Android Studio select the device on the top bar. (There is also a useful Troubleshooter).
5. Eventually grant camera permissions (manually) in the app settings.

💡 Once attached to the mobile phone via USB-C, a popup should show up where the FlirLogger can be launched directly from.



![App Screenshot](./images/screenshot.jpg)


# App Features

These features were implemented:

* Live-time thermal monitoring display
* Color palette picker (lava, rainbow, iron, etc.)
* Extracting the maximum temperature
* Spark graph displaying (max) temperature history
* Periodic logging (with used-defined logging interval)
* Logging capability, export to csv
* Android 13+


## Wish list

* Define an area where temperatures are considered
* Use object-detection (e.g. YOLO)
* Alert capabilities (play sound, send message)
* More sophisticated graph analysis
* `apk` packaging, approval for Play store, iOS
* Local file library (logs and pics) with cloud support


# Experiments

In the practical part of this project, the surface temperature of a [Netgear AirCard 790S](https://www.downloads.netgear.com/files/GDC/datasheet/en/AC790.pdf) pocket router hotspot (accessing mobile 4G internet via SIM) was measured under different workload. For this, *FlirLogger* was capturing on a 1-second interval.

![Experiment Setup](./images/experimental_setup.jpg)

Simultaneously, the network traffic was captured using Windows' native tool `perfmon.exe`. In this tool, total traffic speed (KB/s) on the Wireless network adapter was set as metrics. A graph is displayed (see below), and the measurement can also be exported as a csv file.


![Network Traffic Capture using Windows' `perfmon.exe`](./images/perfmon_exe.png)
![Network Traffic graph](./images/perfmon.png)


## Measurements #1 and #2

Two measurements were conducted under the same experimental protocol:  

| Time        | Duration      | Activity          | Traffic        |
|-------------|---------------|-------------------|----------------|
| 0:17-4:17   | 4:00 min      | Web browsing      | low            |
| 4:17-4:47   | 0:30 min      | Idle/Switching    | minimal        |
| 4:47-8:47   | 4:00 min      | YouTube Streaming | medium-high 💥 |
| 8:47-9:17   | 0:30 min      | Idle/Switching    | minimal        |
| 9:17-13:17  | 4:00 min      | Web browsing      | low            |
| 13:17-14:07 | 0:50 min      | Idle/Switching    | minimal        |
| 14:07-17:57 | 3:50 min      | Download          | high 💥💥      |
| 17:57-22:47 | 4:50 min      | Idle/Switching    | minimal        |
| **total:**  | **22:30 min** |                   |                |

Firstly, some simple web-browsing (*Wikipedia*, *newspapers*) was done during four minutes. After a half minute of break, *YouTube* and *YLE Areena* were opened and streamed for another four minutes. After a short break, a 1.4GB download was initiated, (and stopped after ~4 minutes). The measurement concluded with a ~5-minute cooldown.

The measurement was conducted twice with similar activities. There was a 5-minute break in between measurement #1 and #2. 


# Results

The csv files were post-processed in R statistics with help of Google AI. The following figure displays the traffic in MB/s (orange) versus the surface temperature [°C] (blue) obtained from the app's log files.

![Traffic and Temperature](./images/Rplot.png)

* The peak in traffic load, especially when the download was initiated, caused indeed a noticeable increase in router temperature. The effect occurred with a delay. Furthermore, cooling down took several minutes. 

* When the target device was already heated up, it was nearly impossible to spot anymore temperature difference. This applied particularly to smartphones or laptops. 

* The download speed was much higher in the first measurement. This might be due speed reductions (by the mobile carrier), or unstable 4G network connection?!

* The streaming phase caused more traffic in measurement #2, maybe due to similar reasons, or automatic video quality adjusting by *YouTube* / *YLE* .


![App in action](./images/photo_app.jpg)

# Conclusion

Increased network traffic caused the router's surface temperature to rise. This induces an attack surface using thermal imaging. Attackers can (from distance) measure the temperature and make deductions about the network load. The precision might be too limited for side-channel attacks, for e.g. on CPU/GPU units. But still it could be detected whether systems are idle or not.  

# Summary

This project demonstrated an attack vector using thermal imaging using a [Flir One Pro](https://www.flir.com/products/flir-one-pro/) heat sensor. The camera is attached via USB-C to a smartphone. An Android app **FlirLogger** was successfully developed, rolled out and tested on a Samsung A18 smartphone to display the heat map and log the maximum surface temperature of a Pocket Wi-Fi router. Experiments showed a rise in heat accumulation under increased network traffic load (when e.g. large files are downloaded or streaming occurs).  


![Screenshot of measuring a fridge](./images/screenshot2.jpg)

![Flir One Pro](./images/flir.jpg)

# References

* Flir Atlas Mobile SDK - Developer Hub. <https://flir.custhelp.com/app/answers/detail/a_id/4535/> (login required)
* Niklas Lindorfer / Lindronics (2020). FLIR app on GitHub <https://github.com/Lindronics/flir_app/tree/master>
* Robinhood Spark on GitHub: <https://github.com/robinhood/spark>
* Dan Hill (2016). Introducing Spark: <https://medium.com/robinhood-engineering/introducing-spark-dc17269b83f6>
* YouTube: Code With Cal (2022). How to Change App Icon in Android Studio | Beginner Tutorial <https://www.youtube.com/watch?v=bJjHgWjiAKw>