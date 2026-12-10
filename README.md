# Interval

A movies-and-TV app for Android TV, built around the remote: browse, pick a source, watch, rate.

> **Unofficial, independent fork.** Interval is a fork of [NuvioTV](https://github.com/NuvioMedia/NuvioTV) by NuvioMedia. It is not affiliated with, endorsed by, or supported by NuvioMedia or the Nuvio project. Please don't report Interval issues to Nuvio.

## Status

Early test releases. Download the APK from [Releases](https://github.com/ammarahmeddevv/Interval/releases): `armeabi-v7a` suits most TVs, `universal` works on any. The release build installs as `app.interval.tv`.

## Build from source

```bash
git clone https://github.com/ammarahmeddevv/Interval.git
cd Interval
cp local.example.properties local.properties   # fill in sdk.dir and your own keys
./gradlew :app:assembleFullDebug
```

Builds need JDK 17 and the Android SDK (compileSdk 36). The debug build installs as `app.interval.tv.debug`, so it can sit next to an official Nuvio install.

## Credits

Interval is built on NuvioTV and keeps its addon system, player and much of its code. Thanks to NuvioMedia and every NuvioTV contributor. Upstream's git history is preserved in this repository.

## License

[GNU General Public License v3.0](./LICENSE), the same license as NuvioTV. Interval's source stays open under GPL-3.0.
