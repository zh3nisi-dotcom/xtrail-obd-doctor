import kz.obdfuel.*;
import java.io.*;
import java.lang.reflect.*;
public class ElmTest {
    static Elm make(String resp) throws Exception {
        Elm e = new Elm();
        Field fi = Elm.class.getDeclaredField("in"); fi.setAccessible(true);
        Field fo = Elm.class.getDeclaredField("out"); fo.setAccessible(true);
        final byte[] data = (resp + "\r\r>").getBytes();
        final int[] pos = {-1};
        fi.set(e, new InputStream() {
            public int read() { if (pos[0] < 0 || pos[0] >= data.length) return -1; return data[pos[0]++]; }
            public int available() { return pos[0] < 0 ? 0 : data.length - pos[0]; }
        });
        fo.set(e, new OutputStream() { public void write(int b) {} public void flush() { pos[0] = 0; } });
        return e;
    }
    public static void main(String[] a) throws Exception {
        System.out.println("CAN single, 2 codes: " + make("430201710128").dtc("03"));
        System.out.println("CAN none: " + make("4300").dtc("03"));
        System.out.println("CAN two ECUs: " + make("4301017100\r4300").dtc("03"));
        System.out.println("CAN multi-frame 4 codes: " + make("00B\r0:43040171012803\r1:0004200300AAAA").dtc("03"));
        System.out.println("pending: " + make("47010128").dtc("07"));
        Elm k = make("430171012804200000"); Field fc = Elm.class.getDeclaredField("can"); fc.setAccessible(true); fc.set(k, false); System.out.println("K-line 3 codes: " + k.dtc("03"));
        Elm e = make("41057B\r41057C");
        int[] b = e.pid(0x05); System.out.println("coolant A=" + b[0] + " -> " + (b[0]-40) + "C");
        Elm s = make("4100BE3EB813");
        Method m = Elm.class.getDeclaredMethod("parseSupport", String.class, int.class); m.setAccessible(true);
        m.invoke(s, "4100BE3EB813", 0);
        System.out.println("supported 01-20: " + s.supportedList());
    }
}
