# Gate Sensor Monitor

A reed-switch gate sensor that reports `OPEN` / `CLOSED` events from an Arduino
UNO R4 WiFi to a small Flask server, which forwards them to an Android phone as
Firebase Cloud Messaging (FCM) push notifications.

```
Reed switch (D2) ──► Arduino UNO R4 WiFi ──POST /event──► Flask server ──FCM──► Android app
                                            (X-Token)      (server.py)          (MyFirebaseService)
```
