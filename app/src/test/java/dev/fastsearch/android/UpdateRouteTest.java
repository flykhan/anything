package dev.fastsearch.android;

final class UpdateRouteTest {
    private static int checks;

    public static void main(String[] args) {
        String packageId=UpdateRoute.PRODUCTION_ID;
        check(UpdateRoute.installed(packageId,"github",false)==UpdateRoute.Edition.STANDARD,"GitHub default");
        check(UpdateRoute.installed(packageId,"full",false)==UpdateRoute.Edition.SMS,"GitHub SMS");
        check(UpdateRoute.installed(packageId,"play",false)==UpdateRoute.Edition.PLAY,"Play");
        for(String flavor:new String[]{"github","full","play","future"}) {
            check(UpdateRoute.installed(packageId,flavor,true)==UpdateRoute.Edition.PREVIEW,"debug "+flavor);
            check(UpdateRoute.installed(packageId+".fresh",flavor,false)==UpdateRoute.Edition.PREVIEW,"preview "+flavor);
        }
        check(UpdateRoute.installed(packageId,"other",false)==UpdateRoute.Edition.UNKNOWN,"future flavor fails closed");
        check(UpdateRoute.installed(packageId,null,false)==UpdateRoute.Edition.UNKNOWN,"missing flavor fails closed");
        UpdateRoute.Release current=UpdateRoute.Release.parse("v1.0.3-build.5");
        check("https://github.com/shamrat05/anything/releases/tag/v1.0.3-build.5".equals(current.page()),"checked release page");
        check("https://github.com/shamrat05/anything/releases/download/v1.0.3-build.5/anything.apk"
                .equals(current.download(UpdateRoute.Edition.STANDARD)),"standard pinned download");
        check("https://github.com/shamrat05/anything/releases/download/v1.0.3-build.5/anything-with-sms.apk"
                .equals(current.download(UpdateRoute.Edition.SMS)),"SMS pinned download");
        check(current.download(UpdateRoute.Edition.PLAY)==null,"Play has no APK link");
        check(current.download(UpdateRoute.Edition.PREVIEW)==null,"preview has no production APK link");
        check(current.download(UpdateRoute.Edition.UNKNOWN)==null,"unknown has no APK link");
        check("https://play.google.com/store/apps/details?id=com.callcraftstudio.anything"
                .equals(UpdateRoute.PLAY_LISTING),"production Play listing");
        verdict("v1.0.3-build.5","1.0.3",5,true,UpdateRoute.Result.CURRENT);
        verdict("v1.0.3-build.5","1.0.3",4,true,UpdateRoute.Result.NEWER);
        verdict("v1.0.3-build.5","1.0.3",6,true,UpdateRoute.Result.CURRENT);
        verdict("v1.0.3-build.5","1.0.2",4,true,UpdateRoute.Result.NEWER);
        verdict("v1.0.3-build.5","1.0.2",4,false,UpdateRoute.Result.NO_MATCHING_APK);
        verdict("v1.0.10-build.25","1.0.9",24,true,UpdateRoute.Result.NEWER);
        verdict("v1.2.10-build.250","1.3.0",220,true,UpdateRoute.Result.CURRENT);
        verdict("v1.2.10-build.25","1.2.8",25,true,UpdateRoute.Result.CHECK_RELEASE_NOTES);
        verdict("v1.2.10-build.23","1.2.8",25,true,UpdateRoute.Result.CHECK_RELEASE_NOTES);
        verdict("v1.2.10","1.2.8",25,true,UpdateRoute.Result.CHECK_RELEASE_NOTES);
        verdict("1.2.10-build.30","1.2.8-test",25,true,UpdateRoute.Result.CHECK_RELEASE_NOTES);
        for(String invalid:new String[]{"v1.0.3-build.0","v1.0.3-build.-5","v1.0.3-build.05",
                "v1.0.3-build.2147483648","v1.0.3-rc.1","../v1.0.3-build.6","v1.0.3-build.6#x","v1.0.3-build.6/sms",
                "v1.0.03-build.5","latest","v1.0.3-build.5\n","https://untrusted.invalid/v1.0.3-build.5"})
            check(UpdateRoute.Release.parse(invalid)==null,"reject malformed tag: "+invalid);
        System.out.println("PASS "+checks+" offline app update route assertions.");
    }

    private static void verdict(String tag, String installed, int build, boolean apk, UpdateRoute.Result expected) {
        UpdateRoute.Release release=UpdateRoute.Release.parse(tag);
        check(release!=null&&release.compare(installed,build,apk)==expected,
                tag+" vs "+installed+"/"+build+" (matching APK "+apk+"): "+expected);
    }

    private static void check(boolean pass,String label) {
        if(!pass)throw new AssertionError(label);
        checks++;
    }
}