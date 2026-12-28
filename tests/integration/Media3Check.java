import java.io.*;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
public class Media3Check {
    static final String prefix="androidx/media3/";
    static class Type {Set<String> members=new HashSet<>();List<String> parents=new ArrayList<>();}
    static class API extends HashMap<String,Type>{
        boolean has(String owner,String member){Type t=get(owner);if(t==null)return false;if(t.members.contains(member))return true;for(String p:t.parents)if(has(p,member))return true;return false;}
    }
    static API api(String dir)throws Exception {
        API result=new API();
        for(File f:new File(dir).listFiles()) read(f,new ClassVisitor(Opcodes.ASM9){
            Type type;
            public void visit(int v,int a,String name,String s,String parent,String[] interfaces){type=new Type();result.put(name,type);if(parent!=null)type.parents.add(parent);type.parents.addAll(Arrays.asList(interfaces));}
            public MethodVisitor visitMethod(int a,String name,String d,String s,String[] ex){type.members.add(name+d);return null;}
            public FieldVisitor visitField(int a,String name,String d,String s,Object value){type.members.add(name+d);return null;}
        });return result;
    }
    static void read(File f,ClassVisitor visitor)throws Exception {try(JarFile jar=new JarFile(f)){for(JarEntry e:Collections.list(jar.entries()))if(e.getName().endsWith(".class"))try(InputStream data=jar.getInputStream(e)){new ClassReader(data).accept(visitor,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);}}}
    public static void main(String[]args)throws Exception {
        API old=api(args[0]),next=api(args[1]);Set<String> refs=new TreeSet<>(),missing=new TreeSet<>();
        read(new File(args[2]),new ClassVisitor(Opcodes.ASM9){
            public MethodVisitor visitMethod(int a,String n,String d,String s,String[] ex){return new MethodVisitor(Opcodes.ASM9){
                void check(String o,String n,String d){if(o.startsWith(prefix)&&old.has(o,n+d)){refs.add(o+"."+n+d);if(!next.has(o,n+d))missing.add(o+"."+n+d);}}
                public void visitMethodInsn(int op,String o,String n,String d,boolean itf){check(o,n,d);}
                public void visitFieldInsn(int op,String o,String n,String d){check(o,n,d);}
            };}
        });
        System.out.println(refs.size()+" distinct resolved Media3 method/field references checked from compiled Live TV code. "+missing.size()+" unresolved in 1.8.0.");missing.forEach(System.out::println);if(!missing.isEmpty())System.exit(1);
    }
}
