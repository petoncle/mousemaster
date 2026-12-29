package mousemaster.ocr;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import mousemaster.Os;
import mousemaster.ocr.CaptureCorpus.LogicalScreen;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.windows.ExtendedUser32;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Writes the held-out screens of real websites under src/test/resources/vision. With development
 * as the first argument, it writes the screens of other websites for the development of the
 * recognizer. Each website shows in a Chrome window on each screen of macOS, or on the screen at
 * the right of the main screen of Windows. It is captured at the top of the page, then again
 * lower if the page scrolls more than half the viewport height.
 */
public class CaptureWebsiteCorpus {

    private record Website(String language, String name, String url) {
    }

    /** The monitor of Windows that shows the Chrome window, in pixels, and the top left corner of
     *  the viewport in its capture: the window does not move. */
    private record WindowsScreen(WinDef.RECT bounds, Point viewportTopLeft) {
    }

    private static final Duration settleDuration = Duration.ofMillis(8000),
            scrollSettleDuration = Duration.ofMillis(2500),
            stillPageSettleDuration = Duration.ofMillis(2000),
            windowBoundsSettleDuration = Duration.ofMillis(1000);
    /** The screen at the right of the main screen of Windows, in the coordinates of Chrome: the
     *  main screen is 3840 pixels at 300%. */
    private static final Rectangle windowsScreenRectangle = new Rectangle(1280, 0, 1920, 1080);
    private static final int maxBrightnessDifference = 48;
    private static final double maxDifferentPixelPercent = 0.02;
    /** The fraction of the viewport height that the page scrolls for its second screen. */
    private static final double scrollHeightPercent = 0.9;
    /**
     * The samples find the screenshot of Chrome in the capture of a screen. A sample is one pixel
     * in sampleX columns and sampleY rows, more than edgeBrightnessDifference from its right pixel.
     */
    private static final int sampleX = 11, sampleY = 7, edgeBrightnessDifference = 40;
    private static final int minimumSampleCount = 50, maxViewportX = 100, maxViewportY = 400;
    private static final int matchBrightnessDifference = 8;
    private static final double maxMismatchPercent = 0.05;
    /** A page that Chrome draws the same way in its screenshot and on the screen. */
    private static final String stillPageUrl = "data:text/html,<p style='font:40px serif'>" +
                                               "A still page to find the screen. ".repeat(40);

    private static final List<Website> heldOutWebsites = List.of(
            new Website("en", "npr", "https://www.npr.org/"),
            new Website("en", "usagov", "https://www.usa.gov/"),
            new Website("en", "apple", "https://www.apple.com/"),
            new Website("fr", "lemonde", "https://www.lemonde.fr/"),
            new Website("fr", "servicepublic", "https://www.service-public.fr/"),
            new Website("fr", "decathlon", "https://www.decathlon.fr/"),
            new Website("it", "repubblica", "https://www.repubblica.it/"),
            new Website("it", "governo", "https://www.governo.it/"),
            new Website("it", "ikea", "https://www.ikea.com/it/it/"),
            new Website("de", "spiegel", "https://www.spiegel.de/"),
            new Website("de", "bund", "https://www.bund.de/"),
            new Website("de", "otto", "https://www.otto.de/"),
            new Website("es", "elpais", "https://elpais.com/"),
            new Website("es", "lamoncloa", "https://www.lamoncloa.gob.es/"),
            new Website("es", "elcorteingles", "https://www.elcorteingles.es/"),
            new Website("pt-BR", "g1", "https://g1.globo.com/"),
            new Website("pt-BR", "govbr", "https://www.gov.br/"),
            new Website("pt-BR", "magazineluiza", "https://www.magazineluiza.com.br/"),
            new Website("vi", "vnexpress", "https://vnexpress.net/"),
            new Website("vi", "chinhphu", "https://chinhphu.vn/"),
            new Website("vi", "tiki", "https://tiki.vn/"),
            new Website("tr", "hurriyet", "https://www.hurriyet.com.tr/"),
            new Website("tr", "turkiyegov", "https://www.turkiye.gov.tr/"),
            new Website("tr", "hepsiburada", "https://www.hepsiburada.com/"),
            new Website("id", "kompas", "https://www.kompas.com/"),
            new Website("id", "indonesiagov", "https://indonesia.go.id/"),
            new Website("id", "tokopedia", "https://www.tokopedia.com/"),
            new Website("cs", "idnes", "https://www.idnes.cz/"),
            new Website("cs", "govcz", "https://www.gov.cz/"),
            new Website("cs", "alza", "https://www.alza.cz/"),
            new Website("da", "dr", "https://www.dr.dk/"),
            new Website("da", "borger", "https://www.borger.dk/"),
            new Website("da", "elgiganten", "https://www.elgiganten.dk/"),
            new Website("nl", "nos", "https://nos.nl/"),
            new Website("nl", "rijksoverheid", "https://www.rijksoverheid.nl/"),
            new Website("nl", "bol", "https://www.bol.com/nl/nl/"),
            new Website("nb", "nrk", "https://www.nrk.no/"),
            new Website("nb", "regjeringen", "https://www.regjeringen.no/no/"),
            new Website("nb", "finn", "https://www.finn.no/"),
            new Website("nn", "framtida", "https://framtida.no/"),
            new Website("nn", "regjeringen", "https://www.regjeringen.no/nn/"),
            new Website("nn", "wikipedia", "https://nn.wikipedia.org/wiki/Hovudside"),
            new Website("ms", "bharian", "https://www.bharian.com.my/"),
            new Website("ms", "malaysiagov", "https://www.malaysia.gov.my/"),
            new Website("ms", "astroawani", "https://www.astroawani.com/"),
            new Website("pl", "onet", "https://www.onet.pl/"),
            new Website("pl", "govpl", "https://www.gov.pl/"),
            new Website("pl", "ceneo", "https://www.ceneo.pl/"),
            new Website("ro", "digi24", "https://www.digi24.ro/"),
            new Website("ro", "govro", "https://www.gov.ro/"),
            new Website("ro", "emag", "https://www.emag.ro/"),
            new Website("sv", "svt", "https://www.svt.se/"),
            new Website("sv", "regeringen", "https://www.regeringen.se/"),
            new Website("sv", "clasohlson", "https://www.clasohlson.com/se/"),
            new Website("ru", "lenta", "https://lenta.ru/"),
            new Website("ru", "habr", "https://habr.com/ru/"),
            new Website("ru", "kp", "https://www.kp.ru/"),
            new Website("uk", "pravda", "https://www.pravda.com.ua/"),
            new Website("uk", "kmu", "https://www.kmu.gov.ua/"),
            new Website("uk", "rozetka", "https://rozetka.com.ua/ua/"),
            new Website("zh-Hans", "xinhuanet", "https://www.xinhuanet.com/"),
            new Website("zh-Hans", "govcn", "https://www.gov.cn/"),
            new Website("zh-Hans", "jd", "https://www.jd.com/"),
            new Website("zh-Hant", "ltn", "https://news.ltn.com.tw/"),
            new Website("zh-Hant", "eygov", "https://www.ey.gov.tw/"),
            new Website("zh-Hant", "pchome", "https://24h.pchome.com.tw/"),
            new Website("yue-Hant", "hk01", "https://www.hk01.com/"),
            new Website("yue-Hant", "govhk", "https://www.gov.hk/tc/"),
            new Website("yue-Hant", "wikipedia", "https://zh-yue.wikipedia.org/"),
            new Website("ja", "nhk", "https://www3.nhk.or.jp/news/"),
            new Website("ja", "govonline", "https://www.gov-online.go.jp/"),
            new Website("ja", "rakuten", "https://www.rakuten.co.jp/"),
            new Website("ko", "yna", "https://www.yna.co.kr/"),
            new Website("ko", "govkr", "https://www.gov.kr/"),
            new Website("ko", "gmarket", "https://www.gmarket.co.kr/"),
            new Website("ar", "aljazeera", "https://www.aljazeera.net/"),
            new Website("ar", "youm7", "https://www.youm7.com/"),
            new Website("ar", "noon", "https://www.noon.com/egypt-ar/"),
            new Website("ars", "sabq", "https://sabq.org/"),
            new Website("ars", "mygov", "https://www.my.gov.sa/"),
            new Website("ars", "jarir", "https://www.jarir.com/"),
            new Website("th", "thairath", "https://www.thairath.co.th/"),
            new Website("th", "thaigov", "https://www.thaigov.go.th/"),
            new Website("th", "bigc", "https://www.bigc.co.th/"),
            new Website("en", "apnews", "https://apnews.com/"),
            new Website("en", "cdc", "https://www.cdc.gov/"),
            new Website("en", "johnlewis", "https://www.johnlewis.com/"),
            new Website("fr", "lexpress", "https://www.lexpress.fr/"),
            new Website("fr", "impots", "https://www.impots.gouv.fr/accueil"),
            new Website("fr", "ldlc", "https://www.ldlc.com/"),
            new Website("de", "tagesspiegel", "https://www.tagesspiegel.de/"),
            new Website("de", "bmas", "https://www.bmas.de/"),
            new Website("de", "galaxus", "https://www.galaxus.de/"),
            new Website("it", "ilgiornale", "https://www.ilgiornale.it/"),
            new Website("it", "salute", "https://www.salute.gov.it/"),
            new Website("it", "mediaworld", "https://www.mediaworld.it/"),
            new Website("es", "eldiario", "https://www.eldiario.es/"),
            new Website("es", "dgt", "https://www.dgt.es/"),
            new Website("es", "mediamarkt", "https://www.mediamarkt.es/"),
            new Website("pt-BR", "oglobo", "https://oglobo.globo.com/"),
            new Website("pt-BR", "prefeiturasp", "https://prefeitura.sp.gov.br/"),
            new Website("pt-BR", "kabum", "https://www.kabum.com.br/"),
            new Website("vi", "vietnamplus", "https://www.vietnamplus.vn/"),
            new Website("vi", "gso", "https://www.gso.gov.vn/"),
            new Website("vi", "nguyenkim", "https://www.nguyenkim.com/"),
            new Website("tr", "cnnturk", "https://www.cnnturk.com/"),
            new Website("tr", "ailevecalisma", "https://www.ailevecalisma.gov.tr/"),
            new Website("tr", "teknosa", "https://www.teknosa.com/"),
            new Website("id", "kumparan", "https://kumparan.com/"),
            new Website("id", "kemdikbud", "https://www.kemdikbud.go.id/"),
            new Website("id", "bhinneka", "https://www.bhinneka.com/"),
            new Website("cs", "lidovky", "https://www.lidovky.cz/"),
            new Website("cs", "mzcr", "https://mzd.gov.cz/"),
            new Website("cs", "electroworld", "https://www.electroworld.cz/"),
            new Website("da", "information", "https://www.information.dk/"),
            new Website("da", "skat", "https://skat.dk/"),
            new Website("da", "coolshop", "https://www.coolshop.dk/"),
            new Website("nl", "parool", "https://www.parool.nl/"),
            new Website("nl", "belastingdienst", "https://www.belastingdienst.nl/"),
            new Website("nl", "mediamarkt", "https://www.mediamarkt.nl/"),
            new Website("nb", "nettavisen", "https://www.nettavisen.no/"),
            new Website("nb", "udir", "https://www.udir.no/"),
            new Website("nb", "elkjop", "https://www.elkjop.no/"),
            new Website("nn", "sunnfjord", "https://www.sunnfjord.kommune.no/"),
            new Website("nn", "vikebladet", "https://www.vikebladet.no/"),
            new Website("nn", "aurland", "https://www.aurland.kommune.no/"),
            new Website("ms", "harakahdaily", "https://harakahdaily.net/"),
            new Website("ms", "moegovmy", "https://www.moe.gov.my/"),
            new Website("ms", "harveynorman", "https://www.harveynorman.com.my/"),
            new Website("pl", "rmf24", "https://www.rmf24.pl/"),
            new Website("pl", "podatki", "https://www.podatki.gov.pl/"),
            new Website("pl", "euro", "https://www.euro.com.pl/"),
            new Website("ro", "realitatea", "https://www.realitatea.net/"),
            new Website("ro", "msro", "https://www.ms.ro/"),
            new Website("ro", "evomag", "https://www.evomag.ro/"),
            new Website("sv", "sydsvenskan", "https://www.sydsvenskan.se/"),
            new Website("sv", "polisen", "https://polisen.se/"),
            new Website("sv", "elgigantense", "https://www.elgiganten.se/"),
            new Website("ru", "rg", "https://rg.ru/"),
            new Website("ru", "mid", "https://www.mid.ru/"),
            new Website("ru", "citilink", "https://www.citilink.ru/"),
            new Website("uk", "lb", "https://lb.ua/"),
            new Website("uk", "mon", "https://mon.gov.ua/"),
            new Website("uk", "allo", "https://allo.ua/"),
            new Website("zh-Hans", "ifeng", "https://www.ifeng.com/"),
            new Website("zh-Hans", "nhc", "http://www.nhc.gov.cn/"),
            new Website("zh-Hans", "vip", "https://www.vip.com/"),
            new Website("zh-Hant", "cw", "https://www.cw.com.tw/"),
            new Website("zh-Hant", "moi", "https://www.moi.gov.tw/"),
            new Website("zh-Hant", "eslite", "https://www.eslite.com/"),
            new Website("yue-Hant", "stheadline", "https://www.stheadline.com/"),
            new Website("yue-Hant", "edb", "https://www.edb.gov.hk/"),
            new Website("yue-Hant", "price", "https://www.price.com.hk/"),
            new Website("ja", "toyokeizai", "https://toyokeizai.net/"),
            new Website("ja", "soumu", "https://www.soumu.go.jp/"),
            new Website("ja", "joshin", "https://joshinweb.jp/"),
            new Website("ko", "hankyung", "https://www.hankyung.com/"),
            new Website("ko", "mois", "https://www.mois.go.kr/"),
            new Website("ko", "lotteon", "https://www.lotteon.com/"),
            new Website("ar", "alarab", "https://alarab.co.uk/"),
            new Website("ar", "sis", "https://www.sis.gov.eg/"),
            new Website("ar", "2b", "https://2b.com.eg/ar/"),
            new Website("ars", "alsharq", "https://alsharq.net.sa/"),
            new Website("ars", "mc", "https://mc.gov.sa/ar/"),
            new Website("ars", "saco", "https://www.saco.sa/ar/"),
            new Website("th", "workpointtoday", "https://workpointtoday.com/"),
            new Website("th", "obec", "https://www.obec.go.th/"),
            new Website("th", "bnn", "https://www.bnn.in.th/th"),
            new Website("th", "brighttv", "https://www.brighttv.co.th/"),
            new Website("th", "siamphone", "https://www.siamphone.com/"),
            new Website("th", "thaiware", "https://www.thaiware.com/"),
            new Website("th", "ihavecpu", "https://www.ihavecpu.com/"),
            new Website("th", "officemate", "https://www.officemate.co.th/"),
            new Website("th", "mercular", "https://www.mercular.com/"),
            new Website("th", "egat", "https://www.egat.co.th/home/"),
            new Website("th", "tat", "https://www.tat.or.th/th"),
            new Website("th", "mofth", "https://www.mof.go.th/th/home"),
            new Website("ar", "alwafd", "https://alwafd.news/"),
            new Website("ar", "elfagr", "https://www.elfagr.org/"),
            new Website("ar", "albawabhnews", "https://www.albawabhnews.com/"),
            new Website("ar", "vodafoneeg", "https://web.vodafone.com.eg/ar/home"),
            new Website("ar", "cbe", "https://www.cbe.org.eg/ar"),
            new Website("ars", "moe", "https://moe.gov.sa/ar/"),
            new Website("ars", "sama", "https://www.sama.gov.sa/ar-sa/"),
            new Website("ars", "cma", "https://cma.org.sa/"),
            new Website("ars", "se", "https://www.se.com.sa/ar-sa"),
            new Website("ars", "almarai", "https://www.almarai.com/ar/"),
            new Website("ar", "alghad", "https://alghad.com/"),
            new Website("ar", "alayam", "https://www.alayam.com/"),
            new Website("ar", "rayashop", "https://www.rayashop.com/ar"),
            new Website("ars", "almadina", "https://www.almadina.com/"),
            new Website("ars", "arriyadiyah", "https://arriyadiyah.com/"),
            new Website("ars", "stats", "https://www.stats.gov.sa/ar"),
            new Website("th", "studio7", "https://www.studio7thailand.com/th"),
            new Website("th", "bananastore", "https://www.bananastore.com/"),
            new Website("th", "makro", "https://www.makro.co.th/"),
            new Website("uk", "zaxid", "https://zaxid.net/"),
            new Website("uk", "moyo", "https://www.moyo.ua/"),
            new Website("uk", "liga", "https://www.liga.net/"),
            new Website("en", "abc", "https://www.abc.net.au/news"),
            new Website("en", "currys", "https://www.currys.co.uk/"),
            new Website("en", "nhs", "https://www.nhs.uk/"),
            new Website("nl", "trouw", "https://www.trouw.nl/"),
            new Website("nl", "blokker", "https://www.blokker.nl/"),
            new Website("nl", "rtlnieuws", "https://www.rtlnieuws.nl/"),
            new Website("hu", "portfolio", "https://www.portfolio.hu/"),
            new Website("hu", "nav", "https://nav.gov.hu/"),
            new Website("hu", "origo", "https://www.origo.hu/"),
            new Website("fi", "is", "https://www.is.fi/"),
            new Website("fi", "vero", "https://www.vero.fi/"),
            new Website("fi", "mtvuutiset", "https://www.mtvuutiset.fi/"),
            new Website("et", "ohtuleht", "https://www.ohtuleht.ee/"),
            new Website("et", "emta", "https://www.emta.ee/"),
            new Website("et", "tartu", "https://www.tartu.ee/"),
            new Website("lv", "apollo", "https://www.apollo.lv/"),
            new Website("lv", "riga", "https://www.riga.lv/"),
            new Website("lv", "vid", "https://www.vid.gov.lv/"),
            new Website("lt", "kaunas", "https://www.kaunas.lt/"),
            new Website("lt", "lrs", "https://www.lrs.lt/"),
            new Website("lt", "tv3", "https://www.tv3.lt/"),
            new Website("sk", "bratislava", "https://bratislava.sk/"),
            new Website("sk", "financnasprava", "https://www.financnasprava.sk/"),
            new Website("sk", "teraz", "https://www.teraz.sk/"),
            new Website("sl", "siol", "https://siol.net/"),
            new Website("sl", "ljubljana", "https://www.ljubljana.si/"),
            new Website("sl", "nlb", "https://www.nlb.si/"),
            new Website("hr", "hrt", "https://www.hrt.hr/"),
            new Website("hr", "zagreb", "https://www.zagreb.hr/"),
            new Website("hr", "hzzo", "https://hzzo.hr/"),
            new Website("bs", "oslobodjenje", "https://www.oslobodjenje.ba/"),
            new Website("bs", "sarajevo", "https://www.sarajevo.ba/"),
            new Website("bs", "fena", "https://www.fena.ba/"),
            new Website("sr", "blic", "https://www.blic.rs/"),
            new Website("sr", "rtv", "https://www.rtv.rs/"),
            new Website("sr", "beograd", "https://www.beograd.rs/"),
            new Website("ca", "barcelona", "https://www.barcelona.cat/"),
            new Website("ca", "naciodigital", "https://www.naciodigital.cat/"),
            new Website("ca", "elnacional", "https://www.elnacional.cat/"),
            new Website("gl", "consellodacultura", "https://consellodacultura.gal/"),
            new Website("gl", "coruna", "https://www.coruna.gal/"),
            new Website("gl", "culturagalega", "https://culturagalega.gal/"),
            new Website("eu", "gipuzkoa", "https://www.gipuzkoa.eus/"),
            new Website("eu", "zuzeu", "https://www.zuzeu.eus/"),
            new Website("eu", "ueu", "https://www.ueu.eus/"),
            new Website("is", "dv", "https://www.dv.is/"),
            new Website("is", "skatturinn", "https://www.skatturinn.is/"),
            new Website("is", "reykjavik", "https://reykjavik.is/"),
            new Website("ga", "forasnagaeilge", "https://www.forasnagaeilge.ie/"),
            new Website("ga", "coimisineir", "https://www.coimisineir.ie/"),
            new Website("ga", "nos", "https://nos.ie/"),
            new Website("cy", "senedd", "https://senedd.cymru/"),
            new Website("cy", "amgueddfa", "https://amgueddfa.cymru/"),
            new Website("cy", "eisteddfod", "https://eisteddfod.cymru/"),
            new Website("mt", "newsbook", "https://newsbook.com.mt/"),
            new Website("mt", "akkademja", "https://akkademjatalmalti.org/"),
            new Website("mt", "kunsill", "https://kunsilltalmalti.gov.mt/"),
            new Website("sq", "tatime", "https://www.tatime.gov.al/"),
            new Website("sq", "gazetatema", "https://www.gazetatema.net/"),
            new Website("sq", "rtsh", "https://rtsh.al/"),
            new Website("af", "atkv", "https://www.atkv.org.za/"),
            new Website("af", "litnet", "https://www.litnet.co.za/"),
            new Website("af", "kerkbode", "https://kerkbode.christians.co.za/"),
            new Website("bg", "nova", "https://nova.bg/"),
            new Website("bg", "nra", "https://nra.bg/"),
            new Website("bg", "sofia", "https://www.sofia.bg/"),
            new Website("mk", "telma", "https://telma.com.mk/"),
            new Website("mk", "skopje", "https://skopje.gov.mk/"),
            new Website("mk", "sobranie", "https://www.sobranie.mk/"),
            new Website("be", "budzma", "https://budzma.org/"),
            new Website("be", "nashaniva", "https://nashaniva.com/"),
            new Website("be", "svaboda", "https://www.svaboda.org/"),
            new Website("el", "protothema", "https://www.protothema.gr/"),
            new Website("el", "aade", "https://www.aade.gr/"),
            new Website("el", "cityofathens", "https://www.cityofathens.gr/"),
            new Website("he", "walla", "https://www.walla.co.il/"),
            new Website("he", "israelhayom", "https://www.israelhayom.co.il/"),
            new Website("he", "ivory", "https://www.ivory.co.il/"),
            new Website("fa", "tabnak", "https://www.tabnak.ir/"),
            new Website("fa", "khabaronline", "https://www.khabaronline.ir/"),
            new Website("fa", "isna", "https://www.isna.ir/"),
            new Website("ur", "independenturdu", "https://www.independenturdu.com/"),
            new Website("ur", "humsub", "https://www.humsub.com.pk/"),
            new Website("ur", "urdunews", "https://www.urdunews.com/"));

    /** Other sites for the development of the recognizer: the held-out sites are only for its
     *  score. */
    private static final List<Website> developmentWebsites = List.of(
            new Website("en", "cnn", "https://edition.cnn.com/"),
            new Website("en", "accuweather", "https://www.accuweather.com/"),
            new Website("en", "bestbuy", "https://www.bestbuy.com/"),
            new Website("fr", "lequipe", "https://www.lequipe.fr/"),
            new Website("fr", "caf", "https://www.caf.fr/"),
            new Website("fr", "boulanger", "https://www.boulanger.com/"),
            new Website("it", "ilpost", "https://www.ilpost.it/"),
            new Website("it", "poste", "https://www.poste.it/"),
            new Website("it", "euronics", "https://www.euronics.it/"),
            new Website("de", "stern", "https://www.stern.de/"),
            new Website("de", "arbeitsagentur", "https://www.arbeitsagentur.de/"),
            new Website("de", "thalia", "https://www.thalia.de/"),
            new Website("es", "elconfidencial", "https://www.elconfidencial.com/"),
            new Website("es", "sepe", "https://www.sepe.es/"),
            new Website("es", "carrefour", "https://www.carrefour.es/"),
            new Website("pt-BR", "r7", "https://www.r7.com/"),
            new Website("pt-BR", "saopaulo", "https://www.saopaulo.sp.gov.br/"),
            new Website("pt-BR", "casasbahia", "https://www.casasbahia.com.br/"),
            new Website("vi", "nld", "https://nld.com.vn/"),
            new Website("vi", "moh", "https://moh.gov.vn/"),
            new Website("vi", "fptshop", "https://fptshop.com.vn/"),
            new Website("tr", "cumhuriyet", "https://www.cumhuriyet.com.tr/"),
            new Website("tr", "meb", "https://www.meb.gov.tr/"),
            new Website("tr", "vatan", "https://www.vatanbilgisayar.com/"),
            new Website("id", "okezone", "https://www.okezone.com/"),
            new Website("id", "kemkes", "https://kemkes.go.id/"),
            new Website("id", "traveloka", "https://www.traveloka.com/id-id"),
            new Website("cs", "denik", "https://www.denik.cz/"),
            new Website("cs", "mpsv", "https://www.mpsv.cz/"),
            new Website("cs", "datart", "https://www.datart.cz/"),
            new Website("da", "ekstrabladet", "https://ekstrabladet.dk/"),
            new Website("da", "retsinformation", "https://www.retsinformation.dk/"),
            new Website("da", "proshop", "https://www.proshop.dk/"),
            new Website("nl", "nrc", "https://www.nrc.nl/"),
            new Website("nl", "utrecht", "https://www.utrecht.nl/"),
            new Website("nl", "wehkamp", "https://www.wehkamp.nl/"),
            new Website("nb", "dn", "https://www.dn.no/"),
            new Website("nb", "helsenorge", "https://www.helsenorge.no/"),
            new Website("nb", "jula", "https://www.jula.no/"),
            new Website("nn", "nynorsk", "https://www.nynorsk.no/"),
            new Website("nn", "sunnhordland", "https://www.sunnhordland.no/"),
            new Website("nn", "stord", "https://www.stord.kommune.no/"),
            new Website("ms", "malaysiakini", "https://www.malaysiakini.com/my"),
            new Website("ms", "hasil", "https://www.hasil.gov.my/"),
            new Website("ms", "mudah", "https://www.mudah.my/"),
            new Website("pl", "wprost", "https://www.wprost.pl/"),
            new Website("pl", "nfz", "https://www.nfz.gov.pl/"),
            new Website("pl", "empik", "https://www.empik.com/"),
            new Website("ro", "antena3", "https://www.antena3.ro/"),
            new Website("ro", "mai", "https://www.mai.gov.ro/"),
            new Website("ro", "cel", "https://www.cel.ro/"),
            new Website("sv", "sverigesradio", "https://www.sverigesradio.se/"),
            new Website("sv", "vard1177", "https://www.1177.se/"),
            new Website("sv", "kjell", "https://www.kjell.com/se/"),
            new Website("ru", "vedomosti", "https://www.vedomosti.ru/"),
            new Website("ru", "cbr", "https://www.cbr.ru/"),
            new Website("ru", "mvideo", "https://www.mvideo.ru/"),
            new Website("uk", "nv", "https://nv.ua/ukr/"),
            new Website("uk", "moz", "https://moz.gov.ua/"),
            new Website("uk", "foxtrot", "https://www.foxtrot.com.ua/uk"),
            new Website("zh-Hans", "cctv", "https://www.cctv.com/"),
            new Website("zh-Hans", "moe", "http://www.moe.gov.cn/"),
            new Website("zh-Hans", "dangdang", "https://www.dangdang.com/"),
            new Website("zh-Hant", "storm", "https://www.storm.mg/"),
            new Website("zh-Hant", "edu", "https://www.edu.tw/"),
            new Website("zh-Hant", "ruten", "https://www.ruten.com.tw/"),
            new Website("yue-Hant", "inmediahk", "https://www.inmediahk.net/"),
            new Website("yue-Hant", "lcsd", "https://www.lcsd.gov.hk/tc/"),
            new Website("yue-Hant", "broadway", "https://www.broadway.com.hk/"),
            new Website("ja", "tokyonp", "https://www.tokyo-np.co.jp/"),
            new Website("ja", "maff", "https://www.maff.go.jp/"),
            new Website("ja", "biccamera", "https://www.biccamera.com/"),
            new Website("ko", "mk", "https://www.mk.co.kr/"),
            new Website("ko", "moel", "https://www.moel.go.kr/"),
            new Website("ko", "ssg", "https://www.ssg.com/"),
            new Website("ar", "elwatan", "https://www.elwatannews.com/"),
            new Website("ar", "shorouk", "https://www.shorouknews.com/"),
            new Website("ar", "btech", "https://btech.com/ar/"),
            new Website("ars", "alyaum", "https://www.alyaum.com/"),
            new Website("ars", "argaam", "https://www.argaam.com/ar"),
            new Website("ars", "panda", "https://www.panda.com.sa/"),
            new Website("th", "posttoday", "https://www.posttoday.com/"),
            new Website("th", "mfa", "https://www.mfa.go.th/th"),
            new Website("th", "jib", "https://www.jib.co.th/"),
            new Website("th", "thaich8", "https://www.thaich8.com/"),
            new Website("th", "one31", "https://www.one31.net/"),
            new Website("th", "lotuss", "https://www.lotuss.com/th"),
            new Website("th", "boonthavorn", "https://www.boonthavorn.com/"),
            new Website("th", "mol", "https://www.mol.go.th/"),
            new Website("th", "pea", "https://www.pea.co.th/"),
            new Website("ar", "cabinet", "https://www.cabinet.gov.eg/"),
            new Website("ar", "akhbarelyom", "https://akhbarelyom.com/"),
            new Website("ar", "raneen", "https://www.raneen.com/ar/"),
            new Website("ar", "vetogate", "https://www.vetogate.com/"),
            new Website("ars", "mof", "https://www.mof.gov.sa/"),
            new Website("ars", "almanea", "https://www.almanea.sa/"),
            new Website("ars", "alweeam", "https://www.alweeam.com.sa/"),
            new Website("ars", "tamimi", "https://www.tamimimarkets.com/"));

    /** The document and the open shadow roots in it, in roots. */
    private static final String rootsScript = """
              const roots = [document];
              for (let index = 0; index < roots.length; index++) {
                const elements = document.createTreeWalker(roots[index], NodeFilter.SHOW_ELEMENT);
                for (let element = elements.nextNode(); element; element = elements.nextNode())
                  if (element.shadowRoot) roots.push(element.shadowRoot);
              }
            """;

    /**
     * Each character of the text of the page near the viewport, in its drawn case, or the
     * replacement character when it is not visible. A character is not visible outside the
     * viewport, under something opaque, too small, transparent, blurred, in a text shortened with
     * an ellipsis, or hidden.
     */
    private static final String charactersScript = """
            (() => {
            """ + rootsScript + """
              const minimumOpacity = 0.5, minimumBlurPixels = 1, minimumFontSize = 8,
                minimumTextAlpha = 0.3, viewportMargin = 100;
              const rows = [];
              const characterSegmenter = new Intl.Segmenter('en', {granularity: 'grapheme'});
              const wordSegmenter = new Intl.Segmenter('en', {granularity: 'word'});
              const skipped = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEMPLATE', 'OPTION',
                'TITLE']);
              const alpha = color => {
                const parts = color.match(/[\\d.]+/g) || [];
                return color.includes('/') || color.startsWith('rgba') ? parseFloat(parts.at(-1))
                  : 1;
              };
              const hidingTags = new Set(['IMG', 'VIDEO', 'CANVAS', 'IFRAME', 'svg', 'PICTURE',
                'OBJECT', 'EMBED', 'INPUT', 'TEXTAREA', 'SELECT']);
              const opacityByElement = new Map();
              const opacity = element => {
                if (!element) return 1;
                if (!opacityByElement.has(element))
                  opacityByElement.set(element, parseFloat(getComputedStyle(element).opacity)
                    * opacity(element.parentElement || element.getRootNode().host));
                return opacityByElement.get(element);
              };
              const transparentByElement = new Map();
              const transparent = element => {
                if (!transparentByElement.has(element))
                  transparentByElement.set(element, opacity(element) < minimumOpacity
                    || !hidingTags.has(element.tagName)
                    && [null, '::before', '::after'].every(pseudo => {
                      const style = getComputedStyle(element, pseudo);
                      return alpha(style.backgroundColor) * opacity(element) < minimumOpacity
                        && style.backgroundImage === 'none' && style.backdropFilter === 'none';
                    }));
                return transparentByElement.get(element);
              };
              const blurredByElement = new Map();
              const blurred = element => {
                if (!element) return false;
                if (!blurredByElement.has(element)) {
                  const radius = getComputedStyle(element).filter.match(/blur\\(([\\d.]+)px\\)/);
                  blurredByElement.set(element, radius && parseFloat(radius[1]) >= minimumBlurPixels
                    || blurred(element.parentElement || element.getRootNode().host));
                }
                return blurredByElement.get(element);
              };
              const reachable = (element, x, y) => {
                for (const above of element.getRootNode().elementsFromPoint(x, y)) {
                  if (above === element || element.contains(above)) return true;
                  if (!transparent(above)) return false;
                }
                return false;
              };
              const truncatedByElement = new Map();
              const truncated = element => {
                if (!element) return false;
                if (!truncatedByElement.has(element)) {
                  const style = getComputedStyle(element);
                  truncatedByElement.set(element,
                    style.textOverflow === 'ellipsis' && element.scrollWidth > element.clientWidth
                    || style.webkitLineClamp !== 'none'
                      && element.scrollHeight > element.clientHeight
                    || style.display === 'inline' && truncated(element.parentElement));
                }
                return truncatedByElement.get(element);
              };
              const canonicalLanguage = tag => {
                try {
                  return Intl.getCanonicalLocales(tag)[0];
                }
                catch {
                  return undefined;
                }
              };
              const letter = /[\\p{L}\\p{N}]/u;
              let previous = '';
              const hitTestStyles = roots.map(root => {
                const hitTestStyle = document.createElement('style');
                hitTestStyle.textContent =
                  '*, *::before, *::after { pointer-events: auto !important; }';
                (root === document ? document.head : root).append(hitTestStyle);
                return hitTestStyle;
              });
              for (const root of roots) {
                const walker = document.createTreeWalker(root === document ? document.body : root,
                  NodeFilter.SHOW_TEXT);
                for (let node = walker.nextNode(); node; node = walker.nextNode()) {
                  const element = node.parentElement;
                  const before = previous;
                  previous = node.data;
                  if (!element || skipped.has(element.tagName) || !node.data.trim()) continue;
                  const style = getComputedStyle(element);
                  const visible = element.checkVisibility({opacityProperty: true,
                      visibilityProperty: true})
                    && parseFloat(style.fontSize) >= minimumFontSize
                    && (alpha(style.webkitTextFillColor) >= minimumTextAlpha
                      || style.webkitBackgroundClip === 'text')
                    && !truncated(element) && !blurred(element);
                  const language = canonicalLanguage(element.closest('[lang]')?.lang);
                  const upper = style.textTransform === 'uppercase' || ['small-caps',
                    'all-small-caps', 'petite-caps', 'all-petite-caps']
                    .includes(style.fontVariantCaps);
                  const wordStarts = new Set();
                  if (style.textTransform === 'capitalize')
                    for (const {index, isWordLike} of wordSegmenter.segment(node.data))
                      if (isWordLike && (index > 0 || !letter.test(before.at(-1) || '')
                          || !node.previousSibling && style.display !== 'inline'))
                        wordStarts.add(index);
                  for (const {segment, index} of characterSegmenter.segment(node.data)) {
                    if (!segment.trim()) continue;
                    const range = document.createRange();
                    range.setStart(node, index);
                    range.setEnd(node, index + segment.length);
                    const box = range.getBoundingClientRect();
                    if (box.width === 0 || box.height === 0 || box.bottom < -viewportMargin
                        || box.right < -viewportMargin || box.top > innerHeight + viewportMargin
                        || box.left > innerWidth + viewportMargin) continue;
                    const inside = box.left >= 0 && box.top >= 0 && box.right <= innerWidth
                      && box.bottom <= innerHeight;
                    const shown = visible && inside
                      && reachable(element, box.left + box.width / 2, box.top + box.height / 2);
                    const drawn = upper || wordStarts.has(index)
                      ? segment.toLocaleUpperCase(language)
                      : style.textTransform === 'lowercase' ? segment.toLocaleLowerCase(language)
                      : segment;
                    rows.push([box.left, box.top, box.width, box.height,
                      shown ? drawn : '\\ufffd'].join('\\t'));
                  }
                }
              }
              hitTestStyles.forEach(hitTestStyle => hitTestStyle.remove());
              return rows.join('\\n');
            })()
            """;

    /** Clicks the button that accepts the cookies, if the page shows one. */
    private static final String acceptCookiesScript = """
            (() => {
            """ + rootsScript + """
              const maxTextLength = 40;
              const accept = new RegExp('^(accept|agree|consent|allow|got it|ok$|akzeptier|'
                + 'zustimm|einverstanden|alle akzeptieren|alle zulassen|accepter|j.accepte|'
                + 'tout accepter|aceptar|acepto|aceitar|concordo|accett|zgadzam|akceptuj|'
                + 'přijmout|souhlas|godta|godkend|godkänn|tillad|accepteer|alle accepteren|'
                + 'akkoord|acceptera|kabul|tümünü kabul|setuju|terima|đồng ý|chấp nhận|'
                + 'принять|принимаю|согласен|прийняти|згоден|погоджуюся|同意|接受|全部接受|'
                + 'すべて同意|동의|모두 동의|موافق|قبول|أوافق|ยอมรับ|acceptă|sunt de acord|'
                + 'elfogad|összes elfogadása|egyetértek|hyväksy|nõustu|luba kõik|piekrītu|'
                + 'pieņem|sutinku|priimti|súhlas|prijať|sprejmi|sprejmem|strinjam|prihvat|'
                + 'slažem|прихват|слажем|d.acord|onartu|samþykk|glac|aontaím|derbyn|cytuno|'
                + 'naqbel|aċċetta|prano|aanvaar|stem saam|приемам|приеми|съгласен|'
                + 'прифаќам|прифати|се согласувам|прыняць|прымаю|згодны|згаджаюся|αποδοχή|'
                + 'αποδέχομαι|συμφωνώ|אישור|מסכים|אני מסכים|קבל|پذیرش|متفق|منظور)', 'i');
              for (const element of roots.flatMap(root => [...root.querySelectorAll(
                  'button, [role="button"], a, input[type="button"], input[type="submit"]')])) {
                const text = (element.innerText || element.value || '').trim()
                  .replace(/\\s+/g, ' ');
                if (text.length <= maxTextLength && accept.test(text)
                    && element.checkVisibility()) {
                  element.click();
                  return text;
                }
              }
              return '';
            })()
            """;

    private static final String closeNotificationsScript = """
            const maxDepth = 8, maxRounds = 10;
            const notificationCenter = Application('System Events').processes
              .byName('NotificationCenter');
            const collectCloseActions = (element, depth, found) => {
              if (depth > maxDepth) return found;
              try {
                for (const action of element.actions())
                  if (action.name().startsWith('Name:Close')) found.push(action);
              }
              catch (e) {
              }
              try {
                for (const child of element.uiElements())
                  collectCloseActions(child, depth + 1, found);
              }
              catch (e) {
              }
              return found;
            };
            for (let round = 0; round < maxRounds; round++) {
              const actions = notificationCenter.windows()
                .flatMap(window => collectCloseActions(window, 0, []));
              if (actions.length === 0) break;
              actions[0].perform();
              delay(0.5);
            }
            """;

    /** In points from the top left corner of the main screen. */
    private static final String viewportTopLeftScript = """
            [screenX + outerWidth - innerWidth, screenY + outerHeight - innerHeight].join('\\t')
            """;

    public static void main(String[] args) throws Exception {
        Path directory = Path.of("src/test/resources/vision");
        if (!Files.isDirectory(directory))
            throw new IllegalStateException("run from the project root: " + directory);
        if (Os.windows)
            ExtendedUser32.INSTANCE.SetProcessDpiAwarenessContext(new WinNT.HANDLE(
                    Pointer.createConstant(
                            ExtendedUser32.DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2)));
        List<LogicalScreen> screens = Os.windows ?
                List.of(new LogicalScreen(windowsScreenRectangle, windowsScreenRectangle, 1)) :
                CaptureCorpus.macosScreens();
        boolean development = args.length > 0 && args[0].equals("development");
        List<String> filters = List.of(args).subList(development ? 1 : 0, args.length);
        Process chrome = CaptureCorpus.launchChrome(List.of("--no-startup-window",
                "--window-position=" + screens.getFirst().visibleRectangle().x() + "," +
                screens.getFirst().visibleRectangle().y(), "--window-size=800,600",
                "--disable-site-isolation-trials",
                "--disable-features=IsolateOrigins,site-per-process"));
        try {
            CaptureCorpus connection = new CaptureCorpus();
            connection.open(CaptureCorpus.newBackgroundWindowSocketUrl());
            connection.send("Network.enable", CaptureCorpus.params());
            int windowId = connection.send("Browser.getWindowForTarget", CaptureCorpus.params())
                                     .get("windowId").getAsInt();
            if (Os.windows)
                keepOutOfWindowSwitching(chrome);
            else
                CaptureCorpus.clearMacosScreens(screens);
            for (int screenIndex = 0; screenIndex < screens.size(); screenIndex++) {
                LogicalScreen screen = screens.get(screenIndex);
                Rectangle visibleRectangle = screen.visibleRectangle();
                setWindowBounds(connection, windowId,
                        CaptureCorpus.params("windowState", "normal"));
                setWindowBounds(connection, windowId, CaptureCorpus.params("left",
                        visibleRectangle.x(), "top", visibleRectangle.y(), "width",
                        visibleRectangle.width(), "height", visibleRectangle.height()));
                WindowsScreen windowsScreen = null;
                if (Os.windows) {
                    connection.send("Page.navigate", CaptureCorpus.params("url", stillPageUrl));
                    Thread.sleep(stillPageSettleDuration);
                    windowsScreen = findWindowsScreen(connection);
                }
                else
                    CaptureCorpus.showOnly(chrome.pid());
                for (Website website : development ? developmentWebsites : heldOutWebsites) {
                    if (!filters.isEmpty() && !filters.contains(website.language()) &&
                        !filters.contains(website.name()))
                        continue;
                    String name = (development ? "development-" : "heldout-") +
                                  (Os.windows ? "windows" : "macos") + "-web-" +
                                  website.language() + "-" + website.name() + "-" +
                                  screen.scale() + "x";
                    try {
                        String locale = switch (website.language()) {
                            case "ars" -> "ar-SA";
                            case "yue-Hant" -> "zh-HK";
                            case "zh-Hans" -> "zh-CN";
                            case "zh-Hant" -> "zh-TW";
                            default -> website.language();
                        };
                        connection.send("Network.setExtraHTTPHeaders", CaptureCorpus.params(
                                "headers", CaptureCorpus.params("Accept-Language", locale)));
                        connection.send("Emulation.setLocaleOverride", CaptureCorpus.params());
                        connection.send("Emulation.setLocaleOverride",
                                CaptureCorpus.params("locale", locale.replace('-', '_')));
                        connection.send("Page.navigate",
                                CaptureCorpus.params("url", website.url()));
                        Thread.sleep(settleDuration);
                        writeScreen(connection, directory, name + "-0", screens, screenIndex,
                                windowsScreen);
                        acceptCookies(connection);
                        connection.evaluate("scrollTo(0, innerHeight * " + scrollHeightPercent +
                                            "), ''");
                        Thread.sleep(scrollSettleDuration);
                        if (Boolean.parseBoolean(
                                connection.evaluate("String(scrollY > innerHeight / 2)")))
                            writeScreen(connection, directory, name + "-1", screens, screenIndex,
                                    windowsScreen);
                    }
                    catch (Exception e) {
                        System.out.printf("%-48s failed: %s%n", name, e);
                    }
                }
            }
            connection.close();
        }
        finally {
            CaptureCorpus.quit(chrome);
        }
    }

    /**
     * Takes the windows of Chrome out of Alt+Tab and the taskbar and makes them not activatable.
     * On a screen that the user does not see, Alt+Tab would switch to them by mistake.
     */
    private static void keepOutOfWindowSwitching(Process chrome) {
        Set<Long> processIds = new HashSet<>(chrome.descendants().map(ProcessHandle::pid).toList());
        processIds.add(chrome.pid());
        User32.INSTANCE.EnumWindows((window, data) -> {
            IntByReference processId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(window, processId);
            if (processIds.contains((long) processId.getValue()) &&
                User32.INSTANCE.IsWindowVisible(window)) {
                int extendedStyle = User32.INSTANCE.GetWindowLong(window, WinUser.GWL_EXSTYLE);
                User32.INSTANCE.ShowWindow(window, WinUser.SW_HIDE);
                User32.INSTANCE.SetWindowLong(window, WinUser.GWL_EXSTYLE, extendedStyle |
                        ExtendedUser32.WS_EX_TOOLWINDOW | ExtendedUser32.WS_EX_NOACTIVATE);
                User32.INSTANCE.ShowWindow(window, WinUser.SW_SHOWNOACTIVATE);
            }
            return true;
        }, null);
    }

    private static void setWindowBounds(CaptureCorpus connection, int windowId,
                                        JsonObject bounds) throws Exception {
        connection.send("Browser.setWindowBounds",
                CaptureCorpus.params("windowId", windowId, "bounds", bounds));
        Thread.sleep(windowBoundsSettleDuration);
    }

    /** Runs the script that accepts the cookies in each frame until one clicks: a cookie banner
     *  is often a frame. */
    private static void acceptCookies(CaptureCorpus connection) throws Exception {
        List<JsonObject> frames = new ArrayList<>(List.of(
                connection.send("Page.getFrameTree", CaptureCorpus.params())
                          .getAsJsonObject("frameTree")));
        for (int index = 0; index < frames.size(); index++) {
            JsonObject frame = frames.get(index);
            if (frame.has("childFrames"))
                frame.getAsJsonArray("childFrames")
                     .forEach(child -> frames.add(child.getAsJsonObject()));
            int context = connection.send("Page.createIsolatedWorld", CaptureCorpus.params(
                                            "frameId",
                                            frame.getAsJsonObject("frame").get("id").getAsString()))
                                    .get("executionContextId").getAsInt();
            JsonElement clicked = connection.send("Runtime.evaluate", CaptureCorpus.params(
                                                    "expression", acceptCookiesScript, "contextId",
                                                    context, "returnByValue", true))
                                            .getAsJsonObject("result").get("value");
            if (clicked != null && !clicked.getAsString().isEmpty())
                return;
        }
    }

    /**
     * Writes the capture of the screen and its visible words that have ink and do not move. A
     * word must look the same in the screenshot of Chrome: the hit test misses some overlays.
     */
    private static void writeScreen(CaptureCorpus connection, Path directory, String name,
                                    List<LogicalScreen> screens, int screenIndex,
                                    WindowsScreen windowsScreen) throws Exception {
        LogicalScreen screen = screens.get(screenIndex);
        if (Os.macos)
            CaptureCorpus.run("osascript", "-l", "JavaScript", "-e", closeNotificationsScript);
        String characterRows = connection.evaluate(charactersScript);
        Path file = Files.createTempFile("screen", ".png");
        BufferedImage screenImage;
        if (Os.windows) {
            screenImage = windowsCapture(windowsScreen.bounds());
            ImageIO.write(screenImage, "png", file.toFile());
        }
        else
            screenImage = CaptureCorpus.captureMacosScreen(file, screens.size(), screenIndex);
        BufferedImage chromeImage = chromeScreenshot(connection);
        Point viewportTopLeft = Os.windows ? windowsScreen.viewportTopLeft() :
                macosViewportTopLeft(connection, screen);
        Set<Word> viewportWordsAfterCapture = new HashSet<>(CaptureCorpus.words(
                connection.evaluate(charactersScript), new Point(0, 0), 1));
        double scale = Double.parseDouble(connection.evaluate("String(devicePixelRatio)"));
        List<Word> viewportWords = CaptureCorpus.words(characterRows, new Point(0, 0), 1);
        List<Word> screenWords = CaptureCorpus.words(characterRows, viewportTopLeft, scale);
        List<Word> keptWords = new ArrayList<>();
        int hiddenWordCount = 0, movedWordCount = 0, coveredWordCount = 0;
        for (int wordIndex = 0; wordIndex < viewportWords.size(); wordIndex++) {
            Word screenWord = screenWords.get(wordIndex);
            if (screenWord.text().contains("\ufffd") ||
                !CaptureCorpus.inked(screenWord.rectangle(), screenImage))
                hiddenWordCount++;
            else if (!viewportWordsAfterCapture.contains(viewportWords.get(wordIndex)))
                movedWordCount++;
            else if (differentPixelPercent(screenWord.rectangle(), screenImage, chromeImage,
                    viewportTopLeft) > maxDifferentPixelPercent)
                coveredWordCount++;
            else
                keptWords.add(screenWord);
        }
        Files.move(file, directory.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
        CaptureCorpus.writeWords(directory.resolve(name + "-words.tsv"), keptWords);
        System.out.printf("%-48s %4d words, %4d hidden, %3d moved, %3d covered%n", name,
                keptWords.size(), hiddenWordCount, movedWordCount, coveredWordCount);
    }

    private static BufferedImage chromeScreenshot(CaptureCorpus connection) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(
                connection.send("Page.captureScreenshot", CaptureCorpus.params("format", "png"))
                          .get("data").getAsString())));
    }

    /** In pixels of the capture of the screen. */
    private static Point macosViewportTopLeft(CaptureCorpus connection, LogicalScreen screen)
            throws Exception {
        String[] values = connection.evaluate(viewportTopLeftScript).split("\t");
        return new Point(
                Math.round((Double.parseDouble(values[0]) - screen.rectangle().x()) *
                           screen.scale()),
                Math.round((Double.parseDouble(values[1]) - screen.rectangle().y()) *
                           screen.scale()));
    }

    private static WindowsScreen findWindowsScreen(CaptureCorpus connection) throws Exception {
        BufferedImage chromeImage = chromeScreenshot(connection);
        List<WinUser.MONITORINFO> monitors = new ArrayList<>();
        User32.INSTANCE.EnumDisplayMonitors(null, null, (monitor, context, rectangle, data) -> {
            WinUser.MONITORINFO info = new WinUser.MONITORINFO();
            User32.INSTANCE.GetMonitorInfo(monitor, info);
            monitors.add(info);
            return 1;
        }, null);
        for (WinUser.MONITORINFO monitor : monitors) {
            Point viewportTopLeft =
                    viewportTopLeftInScreen(chromeImage, windowsCapture(monitor.rcMonitor));
            if (viewportTopLeft != null)
                return new WindowsScreen(monitor.rcMonitor, viewportTopLeft);
        }
        throw new IllegalStateException("no screen shows the Chrome window");
    }

    /** The pixels of the screen copied with GDI, in this process: a new process opens a
     *  console. */
    private static BufferedImage windowsCapture(WinDef.RECT bounds) {
        int width = bounds.right - bounds.left, height = bounds.bottom - bounds.top;
        WinDef.HDC screen = User32.INSTANCE.GetDC(null);
        WinDef.HDC memory = GDI32.INSTANCE.CreateCompatibleDC(screen);
        WinDef.HBITMAP bitmap = GDI32.INSTANCE.CreateCompatibleBitmap(screen, width, height);
        try {
            WinNT.HANDLE previous = GDI32.INSTANCE.SelectObject(memory, bitmap);
            GDI32.INSTANCE.BitBlt(memory, 0, 0, width, height, screen, bounds.left, bounds.top,
                    GDI32.SRCCOPY);
            GDI32.INSTANCE.SelectObject(memory, previous);
            WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height;
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            Memory pixels = new Memory((long) width * height * 4);
            GDI32.INSTANCE.GetDIBits(screen, bitmap, 0, height, pixels, info,
                    WinGDI.DIB_RGB_COLORS);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, width, height, pixels.getIntArray(0, width * height), 0, width);
            return image;
        }
        finally {
            GDI32.INSTANCE.DeleteObject(bitmap);
            GDI32.INSTANCE.DeleteDC(memory);
            User32.INSTANCE.ReleaseDC(null, screen);
        }
    }

    /** Where the samples of the screenshot of Chrome have their brightness in the capture of the
     *  screen, or null. */
    private static Point viewportTopLeftInScreen(BufferedImage chromeImage,
                                                 BufferedImage screenImage) {
        List<Point> samples = new ArrayList<>();
        for (int y = 0; y < chromeImage.getHeight(); y += sampleY)
            for (int x = 0; x + 1 < chromeImage.getWidth(); x += sampleX)
                if (Math.abs(CaptureCorpus.brightness(chromeImage.getRGB(x, y)) -
                             CaptureCorpus.brightness(chromeImage.getRGB(x + 1, y))) >
                    edgeBrightnessDifference)
                    samples.add(new Point(x, y));
        if (samples.size() < minimumSampleCount)
            return null;
        int maxMismatchCount = (int) (samples.size() * maxMismatchPercent);
        int lastViewportY =
                Math.min(maxViewportY, screenImage.getHeight() - chromeImage.getHeight());
        int lastViewportX = Math.min(maxViewportX, screenImage.getWidth() - chromeImage.getWidth());
        for (int viewportY = 0; viewportY <= lastViewportY; viewportY++)
            for (int viewportX = 0; viewportX <= lastViewportX; viewportX++) {
                int mismatchCount = 0;
                for (Point sample : samples) {
                    int x = (int) sample.x(), y = (int) sample.y();
                    if (Math.abs(CaptureCorpus.brightness(chromeImage.getRGB(x, y)) -
                                 CaptureCorpus.brightness(
                                         screenImage.getRGB(x + viewportX, y + viewportY))) >
                        matchBrightnessDifference && ++mismatchCount > maxMismatchCount)
                        break;
                }
                if (mismatchCount <= maxMismatchCount)
                    return new Point(viewportX, viewportY);
            }
        return null;
    }

    /**
     * The fraction of the pixels of the rectangle whose brightness differs between the capture
     * and the screenshot of Chrome.
     */
    private static double differentPixelPercent(Rectangle rectangle, BufferedImage screenImage,
                                                BufferedImage chromeImage,
                                                Point viewportTopLeft) {
        int left = rectangle.x(), top = rectangle.y();
        int right = left + rectangle.width(), bottom = top + rectangle.height();
        int viewportX = (int) viewportTopLeft.x(), viewportY = (int) viewportTopLeft.y();
        if (left < Math.max(0, viewportX) || top < Math.max(0, viewportY) ||
            right > screenImage.getWidth() || bottom > screenImage.getHeight() ||
            right - viewportX > chromeImage.getWidth() ||
            bottom - viewportY > chromeImage.getHeight())
            return 1;
        int differentPixelCount = 0;
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++)
                if (Math.abs(CaptureCorpus.brightness(screenImage.getRGB(x, y)) -
                             CaptureCorpus.brightness(
                                     chromeImage.getRGB(x - viewportX, y - viewportY))) >
                    maxBrightnessDifference)
                    differentPixelCount++;
        return (double) differentPixelCount / ((right - left) * (bottom - top));
    }

}
