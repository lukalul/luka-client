package dev.fastpacks.index;

import dev.fastpacks.gui.FastPacksLayout;
import dev.fastpacks.gui.LegacyText;
import dev.fastpacks.preview.PackPreview;
import dev.fastpacks.preview.PackPreviewReader;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.List;
import java.util.zip.*;
import javax.imageio.ImageIO;

public final class PackIndexSelfTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("fastpacks-selftest-");
        try {
            long create = System.nanoTime();
            for (int i=0;i<2000;i++) {
                Path dir = root.resolve("folder"+(i%20)); Files.createDirectories(dir);
                try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(dir.resolve("pack-"+i+".zip")))) {
                    z.putNextEntry(new ZipEntry("pack.mcmeta")); z.write(("{\"pack\":{\"pack_format\":1,\"description\":\"Generated "+i+"\"}}").getBytes("UTF-8")); z.closeEntry();
                }
            }
            long start=System.nanoTime();
            String extras=System.getProperty("luka.extraPacks");
            System.setProperty("luka.extraPacks","false");
            try (PackIndex index = new PackIndex(root.toFile())) {
                List<PackRecord> result=index.refresh(true).get(30, java.util.concurrent.TimeUnit.SECONDS);
                long indexed=System.nanoTime(); List<PackRecord> found=index.search("pack-1999"); long searched=System.nanoTime();
                if(result.size()!=2000 || found.size()!=1) throw new AssertionError("index="+result.size()+", search="+found.size());
                System.out.printf("FastPacks self-check: generated=2000 create=%.1fms index=%.1fms search=%.3fms%n", (start-create)/1e6,(indexed-start)/1e6,(searched-indexed)/1e6);
            } finally {
                if(extras==null)System.clearProperty("luka.extraPacks");else System.setProperty("luka.extraPacks",extras);
            }
            checkPreviews(root.resolve("preview-fixtures"));
            checkText();
            checkOrder(root.resolve("order"));
            checkLayouts();
            checkSceneMesh();
            for(int[] size:new int[][]{{320,240},{427,240},{480,270},{640,360},{960,540}}){
                FastPacksLayout l=FastPacksLayout.calculate(size[0],size[1]);
                if((size[0]>=420)!=(l.scene.width()>0)||l.selectedList.overlaps(l.scene)||l.scene.overlaps(l.done)
                    ||l.scene.right>size[0]||l.scene.bottom>size[1]||l.scene.width()>0&&
                    (l.day.overlaps(l.night)||l.packLabel.overlaps(l.day)||l.packLabel.left<l.scene.left||l.night.right>l.scene.right))
                    throw new AssertionError("scene layout "+size[0]);
            }
            System.out.println("FastPacks Task 2 checks: preview zip+directory+missing+animated+512px PASS; legacy text+clip PASS; layouts scales 1-4 PASS");
        } finally { delete(root); }
    }

    private static void checkSceneMesh(){
        java.util.Map<String,dev.fastpacks.scene.SceneArt.Area> tiles=new java.util.HashMap<>();
        for(String spec:dev.fastpacks.scene.SceneArt.FILES){
            String key=spec.substring(0,spec.indexOf('|')).trim();
            tiles.put(key,new dev.fastpacks.scene.SceneArt.Area(0,0,128,key.startsWith("armor")?64:128));
        }
        int[] pixels=new int[128*128];
        java.util.Arrays.fill(pixels,-1);
        dev.fastpacks.scene.SceneArt sheet=new dev.fastpacks.scene.SceneArt(128,128,pixels,0xff88bb77,tiles);
        dev.fastpacks.scene.SceneMesh mesh=new dev.fastpacks.scene.SceneMesh();
        int[] vertices={0};
        dev.fastpacks.scene.SkyMesh.Sink sink=(x,y,z,u,v,c)->{
            if(!Double.isFinite(x+y+z+u+v)||z<=0||u<0||v<0||u>1||v>1)throw new AssertionError("invalid scene vertex");
            vertices[0]++;
        };
        for(int clock:new int[]{9000,15000,21000}){
            vertices[0]=0;
            mesh.solid(sink,sheet,clock/1000.,clock,.74);
            mesh.blended();
            if(vertices[0]<1000||vertices[0]%4!=0||vertices[0]>24000)throw new AssertionError("scene vertices "+vertices[0]);
        }
    }

    private static void checkPreviews(Path fixtures) throws Exception {
        Files.createDirectories(fixtures);
        Path zip=fixtures.resolve("items.zip");
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(zip))){
            z.putNextEntry(new ZipEntry("assets/minecraft/textures/items/diamond_sword.png"));z.write(png(image(16,32,Color.RED,Color.BLUE)));z.closeEntry();
        }
        PackPreview zipped=PackPreviewReader.read(zip.toFile());
        if(zipped.items.size()!=1||zipped.items.get(0).image.getHeight()!=16||zipped.items.get(0).image.getRGB(2,2)!=Color.RED.getRGB())throw new AssertionError("animated zip first-frame preview failed");
        Path dir=fixtures.resolve("directory-pack/assets/minecraft/textures/items");Files.createDirectories(dir);ImageIO.write(image(512,512,Color.GREEN,Color.GREEN),"png",dir.resolve("diamond_helmet.png").toFile());
        PackPreview directory=PackPreviewReader.read(fixtures.resolve("directory-pack").toFile());
        if(directory.items.size()!=1||directory.items.get(0).image.getWidth()!=64)throw new AssertionError("large directory preview failed");
        Path empty=fixtures.resolve("empty.zip");try(ZipOutputStream ignored=new ZipOutputStream(Files.newOutputStream(empty))){}
        if(!PackPreviewReader.read(empty.toFile()).items.isEmpty())throw new AssertionError("missing-items preview failed");
    }
    private static BufferedImage image(int w,int h,Color first,Color rest){BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<h;y++)for(int x=0;x<w;x++)image.setRGB(x,y,y<w?first.getRGB():rest.getRGB());return image;}
    private static byte[] png(BufferedImage image)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();}
    private static void checkOrder(Path dir) throws Exception {
        PackRecord a=new PackRecord(new File("a"),"a.zip",false,100),b=new PackRecord(new File("b"),"B.zip",false,300),c=new PackRecord(new File("c"),"c.zip",false,100);
        java.util.ArrayList<PackRecord> rows=new java.util.ArrayList<>(java.util.Arrays.asList(c,b,a));
        rows.sort((x,y)->PackRecord.compare(x,y,false));if(rows.get(0)!=a||rows.get(1)!=b||rows.get(2)!=c)throw new AssertionError("order by name");
        rows.sort((x,y)->PackRecord.compare(x,y,true));if(rows.get(0)!=b||rows.get(1)!=a||rows.get(2)!=c)throw new AssertionError("newest first");
        // a pack made years ago and copied in now is new
        Files.createDirectories(dir);Path old=dir.resolve("old.zip");long before=System.currentTimeMillis();Files.write(old,new byte[1]);
        Files.setLastModifiedTime(old,java.nio.file.attribute.FileTime.fromMillis(1000000000000L));
        if(new PackRecord(old.toFile(),"old.zip",false).added<before-5000)throw new AssertionError("a copied pack counts as old");
    }
    private static void checkText(){
        String cleaned=LegacyText.cleanName("! Â§9Â§lDeproved   Â§bÂ§lEdit.zip");
        if(!cleaned.equals("§9§lDeproved §b§lEdit"))throw new AssertionError("legacy clean: "+cleaned);
        LegacyText.Width metric=s->s.replaceAll("§.","").length()*6;
        String clipped=LegacyText.clip("§a123456789",36,metric);
        if(metric.width(clipped)>36||!clipped.endsWith("..."))throw new AssertionError("clip: "+clipped);
    }
    private static void checkLayouts(){int[][] displays={{854,480},{1920,1080}};for(int[]d:displays)for(int requested=1;requested<=4;requested++){int scale=1;while(scale<requested&&d[0]/(scale+1)>=320&&d[1]/(scale+1)>=240)scale++;FastPacksLayout l=FastPacksLayout.calculate((int)Math.ceil(d[0]/(double)scale),(int)Math.ceil(d[1]/(double)scale));if(l.search.overlaps(l.breadcrumb)||l.breadcrumb.overlaps(l.availableHeading)||l.availableHeading.overlaps(l.availableList)||l.availableList.overlaps(l.openFolder)||l.selectedList.overlaps(l.folders)||l.openFolder.overlaps(l.random)||l.random.overlaps(l.done)||l.openFolder.overlaps(l.done)||l.done.overlaps(l.folders))throw new AssertionError("layout overlap "+d[0]+"x"+d[1]+" scale "+requested);}}
    private static void delete(Path p) throws IOException { if(!Files.exists(p)) return; try(java.util.stream.Stream<Path> s=Files.walk(p)){ s.sorted(java.util.Comparator.reverseOrder()).forEach(x->{try{Files.deleteIfExists(x);}catch(IOException ignored){}}); } }
}
