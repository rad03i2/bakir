import com.android.apksig.ApkVerifier;
import java.io.File;

/** تشغيل: java -cp apksig.jar tools/android/Verify.java app.apk */
public class Verify {
    public static void main(String[] a) throws Exception {
        ApkVerifier.Result r = new ApkVerifier.Builder(new File(a[0])).setMinCheckedPlatformVersion(29).build().verify();
        System.out.println("verified=" + r.isVerified() + " v1=" + r.isVerifiedUsingV1Scheme() + " v2=" + r.isVerifiedUsingV2Scheme());
        for (Object e : r.getErrors()) System.out.println("ERROR: " + e);
        for (Object w : r.getWarnings()) System.out.println("WARN: " + w);
        for (java.security.cert.X509Certificate c : r.getSignerCertificates()) System.out.println("signer: " + c.getSubjectX500Principal());
        if (!r.isVerified()) System.exit(1);
    }
}
