import java.io.File;
import javax.imageio.ImageIO;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
class DecodeQr {
    public static void main(String[] args) throws Exception {
        var image=ImageIO.read(new File(args[0]));
        int w=image.getWidth(), h=image.getHeight();
        var pixels=image.getRGB(0,0,w,h,null,0,w);
        var source=new RGBLuminanceSource(w,h,pixels);
        System.out.print(new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText());
    }
}
