import org.jsoup.Jsoup;
import java.io.File;
class DirectoryCheck {
    public static void main(String[] args)throws Exception {
        var doc=Jsoup.parse(new File(args[0]),"UTF-8");
        var links=doc.select("[data-key] .card .title a[href^=/shows/]");
        System.out.println(links.size());System.out.println(doc.selectFirst("link[rel=next],li.next:not(.disabled) a")!=null);
        links.stream().limit(3).forEach(a->System.out.println(a.text()));
    }
}
