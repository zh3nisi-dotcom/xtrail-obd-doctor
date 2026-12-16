import kz.obdfuel.*; import java.io.*;
public class LiveReal { public static void main(String[] a) throws Exception {
  LogData d = LogData.parse(new FileReader(a[0])); CoolingLive c = new CoolingLive();
  double[] t=d.raw("t_ms"), e=d.raw("coolant"), v=d.get("speed"); String last="";
  for (int i=0;i<d.n;i++) if(!Double.isNaN(e[i])){ c.add(t[i]/1000,e[i],v[i]); String st=c.status().replaceAll(" · [+-][0-9.]+ °C/мин",""); if(!st.equals(last)){System.out.printf("  %5.1f мин ОЖ %3.0f  %s%n",t[i]/60000,e[i],c.status()); last=st;} }
}}
