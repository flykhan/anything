#!/usr/bin/env bash
set -euo pipefail
if [ "$#" != 2 ]; then echo "Usage: $0 <compiled app and test Java classes> <android.jar>"; exit 2; fi
if [[ ! -f "$1/dev/fastsearch/android/CloudDocumentsMutationCases.class" || ! -f "$2" ]]; then
  echo 'Compile app and CloudDocumentsMutationCases with the Android SDK first.' >&2; exit 2
fi
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/android/net" "$tmp/android/provider" "$tmp/classes"
# Minimal fixture-only URI behavior on a host JVM. Never shadows Android APIs
# on a phone or in an APK. No SAF behavior, grants, picker, or runtime claimed.
cat > "$tmp/android/net/Uri.java" <<'JAVA'
package android.net;
import java.util.*;
import java.net.URI;
public final class Uri {
    private final URI value;
    private Uri(String s){value=URI.create(s);}
    public static Uri parse(String s){return new Uri(s);}
    public String getScheme(){return value.getScheme();}
    public String getAuthority(){return value.getAuthority();}
    public String getQuery(){return value.getQuery();}
    public String getFragment(){return value.getFragment();}
    public List<String> getPathSegments(){
        List<String> result=new ArrayList<>();
        for(String item:value.getPath().split("/"))if(!item.isEmpty())result.add(item);
        return result;
    }
}
JAVA
cat > "$tmp/android/provider/DocumentsContract.java" <<'JAVA'
package android.provider;
import android.net.Uri;
public final class DocumentsContract {
    public static Uri buildDocumentUriUsingTree(Uri tree,String id){
        return Uri.parse("content://"+tree.getAuthority()+"/tree/"+getTreeDocumentId(tree)+"/document/"+id);
    }
    public static String getTreeDocumentId(Uri uri){return uri.getPathSegments().get(1);}
    public static String getDocumentId(Uri uri){return uri.getPathSegments().get(3);}
}
JAVA
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp/classes" "$tmp/android/net/Uri.java" "$tmp/android/provider/DocumentsContract.java"
java -cp "$tmp/classes:$1:$2" dev.fastsearch.android.CloudDocumentsMutationCases
