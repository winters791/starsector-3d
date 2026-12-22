import os
import sys
import glob
import subprocess
import shutil

MOD_DIR = os.path.abspath(os.path.dirname(__file__))
GAME_DIR = os.path.abspath(r"C:\Users\keshav\Downloads\starsector_env\game\starsector-core")
JRE_JAVA = os.path.abspath(r"C:\Users\keshav\Downloads\starsector_env\game\jre\bin\java.exe")
JAVAC = r"C:\Program Files\Java\jdk-21.0.12\bin\javac.exe"
JAR = r"C:\Program Files\Java\jdk-21.0.12\bin\jar.exe"

CP_JARS = [
    os.path.join(GAME_DIR, "starfarer.api.jar"),
    os.path.join(GAME_DIR, "lwjgl.jar"),
    os.path.join(GAME_DIR, "lwjgl_util.jar"),
    os.path.join(GAME_DIR, "log4j-1.2.9.jar"),
    os.path.join(GAME_DIR, "json.jar"),
]
CP = ";".join(CP_JARS)
BUILD_DIR = os.path.join(MOD_DIR, "build")
CLASSES_DIR = os.path.join(BUILD_DIR, "classes")
TOOLS_DIR = os.path.join(BUILD_DIR, "tools")
MOD_JAR = os.path.join(MOD_DIR, "jars", "Starsector3D.jar")
NATIVE_DIR = os.path.join(GAME_DIR, "native", "windows")

def build_mod():
    print(f"[*] Compiling src/ against {GAME_DIR}...")
    os.makedirs(CLASSES_DIR, exist_ok=True)
    os.makedirs(os.path.dirname(MOD_JAR), exist_ok=True)
    sources = glob.glob(os.path.join(MOD_DIR, "src", "**", "*.java"), recursive=True)
    argfile = os.path.join(BUILD_DIR, "sources.txt")
    with open(argfile, "w", encoding="utf-8") as f:
        for s in sources:
            f.write(f'"{s.replace(chr(92), "/")}"\n')
    cmd = [
        JAVAC,
        "--release", "17",
        "-encoding", "UTF-8",
        "-Xlint:all,-serial,-processing",
        "-cp", CP,
        "-d", CLASSES_DIR,
        f"@{argfile}"
    ]
    subprocess.run(cmd, check=True)
    subprocess.run([JAR, "cf", MOD_JAR, "-C", CLASSES_DIR, "."], check=True)
    class_count = len(glob.glob(os.path.join(CLASSES_DIR, "**", "*.class"), recursive=True))
    print(f"[+] Built {MOD_JAR} ({class_count} classes)")

def build_tools():
    build_mod()
    print("[*] Compiling src-tools/...")
    os.makedirs(TOOLS_DIR, exist_ok=True)
    sources = glob.glob(os.path.join(MOD_DIR, "src-tools", "**", "*.java"), recursive=True)
    argfile = os.path.join(BUILD_DIR, "tool-sources.txt")
    with open(argfile, "w", encoding="utf-8") as f:
        for s in sources:
            f.write(f'"{s.replace(chr(92), "/")}"\n')
    tool_cp = f"{CP};{CLASSES_DIR}"
    cmd = [
        JAVAC,
        "--release", "17",
        "-encoding", "UTF-8",
        "-cp", tool_cp,
        "-d", TOOLS_DIR,
        f"@{argfile}"
    ]
    subprocess.run(cmd, check=True)
    print(f"[+] Built tools in {TOOLS_DIR}")

def run_tool(main_class, extra_args=None, env_override=None):
    build_tools()
    tool_cp = f"{CP};{CLASSES_DIR};{TOOLS_DIR}"
    cmd = [
        JRE_JAVA,
        "-Djava.awt.headless=true",
        f"-Djava.library.path={NATIVE_DIR}",
        "-cp", tool_cp,
        main_class,
        GAME_DIR,
        BUILD_DIR
    ]
    if extra_args:
        cmd.extend(extra_args)
    env = os.environ.copy()
    if env_override:
        env.update(env_override)
    print(f"[*] Running {main_class}...")
    subprocess.run(cmd, check=True, env=env)

def install_mod():
    build_mod()
    dest_mods = os.path.abspath(r"C:\Users\keshav\Downloads\starsector_env\game\mods")
    dest_s3d = os.path.join(dest_mods, "starsector3d")
    os.makedirs(dest_s3d, exist_ok=True)
    shutil.copy2(os.path.join(MOD_DIR, "mod_info.json"), os.path.join(dest_s3d, "mod_info.json"))
    dest_jars = os.path.join(dest_s3d, "jars")
    os.makedirs(dest_jars, exist_ok=True)
    shutil.copy2(MOD_JAR, os.path.join(dest_jars, "Starsector3D.jar"))
    dest_data = os.path.join(dest_s3d, "data")
    if os.path.exists(dest_data):
        shutil.rmtree(dest_data)
    shutil.copytree(os.path.join(MOD_DIR, "data"), dest_data)
    enabled_mods_path = os.path.join(dest_mods, "enabled_mods.json")
    with open(enabled_mods_path, "w", encoding="utf-8") as f:
        f.write('{"enabledMods":["starsector3d"]}\n')
    print(f"[+] Installed Starsector 3D to {dest_s3d} and enabled in {enabled_mods_path}")

if __name__ == "__main__":
    action = sys.argv[1] if len(sys.argv) > 1 else "mod"
    if action == "mod":
        build_mod()
    elif action == "install":
        install_mod()
    elif action == "tools":
        build_tools()
    elif action == "bench":
        run_tool("s3d.tools.FlightBench")
    elif action == "combat":
        run_tool("s3d.tools.CombatBench")
    elif action == "core":
        build_tools()
        core_cp = f"{os.path.join(GAME_DIR, 'json.jar')};{CLASSES_DIR};{TOOLS_DIR}"
        cmd = [JRE_JAVA, "-Djava.awt.headless=true", "-cp", core_cp, "s3d.tools.CoreSuite"]
        print("[*] Running s3d.tools.CoreSuite...")
        subprocess.run(cmd, check=True)
    elif action == "arena":
        run_tool("s3d.tools.AiArena", extra_args=sys.argv[2:])
    else:
        print("Unknown action:", action)
