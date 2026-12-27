import shutil
main='android/app/src/main/'
shutil.copy('offline/OfflineActivity.java',main+'java/app/vercel/hopanywhere/')
m=open(main+'AndroidManifest.xml').read()
a='''<activity android:name=".OfflineActivity" android:exported="true" android:theme="@android:style/Theme.DeviceDefault.NoActionBar" android:configChanges="orientation|screenSize|screenLayout|keyboardHidden|uiMode">
<intent-filter><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.DEFAULT"/><data android:scheme="hopanywhere" android:host="offline"/></intent-filter>
</activity>
</application>'''
open(main+'AndroidManifest.xml','w').write(m.replace('</application>',a,1))
open('android/app/build.gradle','a').write("\ndependencies { implementation 'com.google.zxing:core:3.5.3' }\n")
