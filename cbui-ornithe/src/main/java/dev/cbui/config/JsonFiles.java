package dev.cbui.config;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class JsonFiles {
    public static JsonObject read(File source)throws IOException{try(Reader reader=new InputStreamReader(new FileInputStream(source),StandardCharsets.UTF_8)){return new JsonParser().parse(reader).getAsJsonObject();}}
    public static void writeAtomic(File destination,JsonObject root)throws IOException{
        File parent=destination.getParentFile();if(parent!=null&&!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Could not create "+parent);
        File temp=new File(destination.getPath()+".tmp");try(Writer writer=new OutputStreamWriter(new FileOutputStream(temp),StandardCharsets.UTF_8)){new GsonBuilder().setPrettyPrinting().create().toJson(root,writer);}
        // one step, so there is no moment without a config (the old way deleted first: a crash in between lost everything)
        try{Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException e){Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.REPLACE_EXISTING);}
    }
    private JsonFiles(){ }
}
