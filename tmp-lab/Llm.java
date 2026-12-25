package com.bspblueprint.aihelper.llm;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class Llm {
  native void nativeInit(String d); native int nativeLoad(int slot,String p,int ctx,int w,int r,long wc,long rc,boolean nt,int gpu); native String nativeGpu(String p);
  native int[] nativeLikely(int slot,String[] roles,byte[][] texts,int[] given,int n); native long[] nativeSpeed(int slot,int r,int w); native void nativeUnload(int slot);
  static byte[] b(String s){return s.getBytes(StandardCharsets.UTF_8);}
  public static void main(String[] a) throws Exception {
    System.load(a[0]+"/libaihelper.so"); Llm l=new Llm(); l.nativeInit(a[0]);
    String[] q={"What is the capital of France?","Explain the difference between a mutex and a spinlock, and when to use each.","Notes: The board starts from ROM code, which loads the first stage into internal memory. That stage sets up the clocks and the external memory, then loads U-Boot. U-Boot reads the kernel and the device tree from flash, passes the boot arguments, and starts the kernel. The kernel mounts the root file system and starts the first program.\n\nWhich step sets up the external memory, and what happens after it?"};
    String gpu=a[2].equals("-")?"":l.nativeGpu(a[2]); System.out.println("GPU '"+gpu+"'");
    List<int[]> right=new ArrayList<>();
    for (int layers : gpu.isEmpty()? new int[]{0}: new int[]{0,999,12}) {
      System.out.println("LOAD "+layers+" -> "+l.nativeLoad(1,a[1],1024,4,4,0,0,true,layers));
      for (int i=0;i<q.length;i++) { String[] r={"user"}; byte[][] t={b(q[i])};
        if (layers==0){ int[] w=l.nativeLikely(1,r,t,new int[0],32); right.add(w); int[] again=l.nativeLikely(1,r,t,w,0); System.out.println("SELF "+i+" "+Arrays.equals(w,again)+" "+w.length); int[] wrong=l.nativeLikely(1,r,new byte[][]{b("Tell me a joke about cats.")},w,0); int s=0; for(int k=0;k<w.length;k++) if(w[k]==wrong[k]) s++; System.out.println("OTHER TEXT same "+s+" of "+w.length);}
        else { int[] w=right.get(i); int[] g=l.nativeLikely(1,r,t,w,0); int s=0; for(int k=0;k<Math.min(w.length,g.length);k++) if(w[k]==g[k]) s++; System.out.println("CHIP layers "+layers+" text "+i+": "+s+" of "+w.length); } }
      long[] sp=l.nativeSpeed(1,48,8); System.out.println("SPEED "+layers+" "+Arrays.toString(sp));
    }
    l.nativeUnload(1); System.out.println("END");
  }
}
