package dev.fastsearch.android;

import android.content.Intent;
import android.net.Uri;

/** Explicit system chooser whose only app-supplied input to the destination is the reviewed HTTPS URL. */
final class BrowserExternalLink {
    private BrowserExternalLink(){}
    static Intent chooser(String reviewedUrl){
        // Android's HTTPS intent filters are case-sensitive; never silently rewrite a reviewed URI.
        if(reviewedUrl==null||!reviewedUrl.startsWith("https://")
                ||BrowserRules.browsingHttps(reviewedUrl)==null)return null;
        Intent target=new Intent(Intent.ACTION_VIEW,Uri.parse(reviewedUrl)).addCategory(Intent.CATEGORY_BROWSABLE);
        return Intent.createChooser(target,"Open HTTPS link");
    }
}
