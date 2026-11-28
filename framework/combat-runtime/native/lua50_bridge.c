#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "lua.h"
#include "lauxlib.h"
#include "lualib.h"
typedef char require_64_bit_size_t[(sizeof(size_t)==8&&sizeof(void*)==8)?1:-1];

typedef struct {
    lua_State *lua;
    JNIEnv *env;
    jobject host;
    jclass runtime;
    jmethodID call;
    jthrowable fault;
    int budget;
    const char *entry;
    jobject arguments;
    jobject result;
} Bridge;

static Bridge *context(lua_State *lua) {
    Bridge *bridge;
    lua_pushliteral(lua, "combatcontent.bridge");
    lua_rawget(lua, LUA_REGISTRYINDEX);
    bridge = (Bridge *)lua_touserdata(lua, -1);
    lua_pop(lua, 1);
    return bridge;
}
static void fail(JNIEnv *env, const char *message) {
    jclass type = (*env)->FindClass(env, "java/lang/IllegalStateException");
    (*env)->ThrowNew(env, type, message ? message : "Lua failure");
    (*env)->DeleteLocalRef(env, type);
}
static jobject read_value(Bridge *bridge, int index, int depth);
static void push_value(Bridge *bridge, jobject value, int depth);
static int instance(JNIEnv *env, jobject value, const char *name);
static jobject read_string(Bridge *bridge, int index) {
    size_t size;
    const char *bytes = lua_tostring(bridge->lua, index);
    size = lua_strlen(bridge->lua,index);
    JNIEnv *env = bridge->env;
    jbyteArray array = (*env)->NewByteArray(env, (jsize)size);
    jobject result;
    jmethodID decode = (*env)->GetStaticMethodID(env, bridge->runtime, "decodeString", "([B)Ljava/lang/Object;");
    if (!array) return NULL;
    (*env)->SetByteArrayRegion(env, array, 0, (jsize)size, (const jbyte *)bytes);
    result = (*env)->CallStaticObjectMethod(env, bridge->runtime, decode, array);
    (*env)->DeleteLocalRef(env, array);
    return result;
}
static void push_bytes(Bridge *bridge, jbyteArray array) {
    JNIEnv *env = bridge->env;
    jsize size = (*env)->GetArrayLength(env, array);
    jbyte *bytes = (*env)->GetByteArrayElements(env, array, NULL);
    if (!bytes) luaL_error(bridge->lua, "host string allocation failed");
    lua_pushlstring(bridge->lua, (const char *)bytes, (size_t)size);
    (*env)->ReleaseByteArrayElements(env, array, bytes, JNI_ABORT);
}

static int host_call(lua_State *lua) {
    Bridge *bridge = context(lua);
    JNIEnv *env = bridge->env;
    int count = lua_gettop(lua);
    int i;
    jclass list_type = (*env)->FindClass(env, "java/util/ArrayList");
    jmethodID constructor = (*env)->GetMethodID(env, list_type, "<init>", "()V");
    jmethodID add = (*env)->GetMethodID(env, list_type, "add", "(Ljava/lang/Object;)Z");
    jobject arguments = (*env)->NewObject(env, list_type, constructor);
    jobject function = read_string(bridge, lua_upvalueindex(1));
    jobject result;
    for (i = 1; i <= count; i++) {
        jobject argument = read_value(bridge, i, 0);
        (*env)->CallBooleanMethod(env, arguments, add, argument);
        if (argument) (*env)->DeleteLocalRef(env, argument);
    }
    result = (*env)->CallObjectMethod(env, bridge->host, bridge->call, function, arguments);
    (*env)->DeleteLocalRef(env, function);
    (*env)->DeleteLocalRef(env, arguments);
    (*env)->DeleteLocalRef(env, list_type);
    if ((*env)->ExceptionCheck(env)) {
        if (!bridge->fault) bridge->fault = (*env)->ExceptionOccurred(env);
        (*env)->ExceptionClear(env);
        return luaL_error(lua, "host callback failed");
    }
    if (result && instance(env,result,"dev/combatcontent/runtime/Lua50Runtime$Results")) {
        jclass result_type=(*env)->GetObjectClass(env,result);
        jmethodID values_method=(*env)->GetMethodID(env,result_type,"values","()Ljava/util/List;");
        jobject values=(*env)->CallObjectMethod(env,result,values_method);
        jclass values_type=(*env)->FindClass(env,"java/util/List");
        jmethodID size=(*env)->GetMethodID(env,values_type,"size","()I");
        jmethodID get=(*env)->GetMethodID(env,values_type,"get","(I)Ljava/lang/Object;");
        int n=(*env)->CallIntMethod(env,values,size);
        if (n > 4096 || !lua_checkstack(lua,n)) return luaL_error(lua,"host results exceed stack contract");
        for(i=0;i<n;i++) {
            jobject value=(*env)->CallObjectMethod(env,values,get,i);
            push_value(bridge,value,0);if(value)(*env)->DeleteLocalRef(env,value);
        }
        (*env)->DeleteLocalRef(env,result_type);(*env)->DeleteLocalRef(env,values_type);
        (*env)->DeleteLocalRef(env,values);(*env)->DeleteLocalRef(env,result);
        return n;
    }
    push_value(bridge, result, 0);
    if (result) (*env)->DeleteLocalRef(env, result);
    return 1;
}

static jobject read_value(Bridge *bridge, int index, int depth) {
    JNIEnv *env = bridge->env;
    lua_State *lua = bridge->lua;
    jclass type;
    jmethodID method;
    jobject result = NULL;
    if (!lua_checkstack(lua,8)) luaL_error(lua,"Lua result stack exceeds host contract");
    if (depth > 20) luaL_error(lua, "Lua result nesting exceeds host contract");
    switch (lua_type(lua, index)) {
    case LUA_TBOOLEAN:
        type = (*env)->FindClass(env, "java/lang/Boolean");
        method = (*env)->GetStaticMethodID(env, type, "valueOf", "(Z)Ljava/lang/Boolean;");
        result = (*env)->CallStaticObjectMethod(env, type, method, (jboolean)lua_toboolean(lua,index));
        (*env)->DeleteLocalRef(env, type); break;
    case LUA_TNUMBER:
        type = (*env)->FindClass(env, "java/lang/Double");
        method = (*env)->GetStaticMethodID(env, type, "valueOf", "(D)Ljava/lang/Double;");
        result = (*env)->CallStaticObjectMethod(env, type, method, (jdouble)lua_tonumber(lua,index));
        (*env)->DeleteLocalRef(env, type); break;
    case LUA_TSTRING:
        result = read_string(bridge,index); break;
    case LUA_TTABLE: {
        int absolute = index > 0 ? index : lua_gettop(lua) + index + 1;
        int count = 0;
        type = (*env)->FindClass(env, "java/util/LinkedHashMap");
        method = (*env)->GetMethodID(env, type, "<init>", "()V");
        result = (*env)->NewObject(env, type, method);
        method = (*env)->GetMethodID(env, type, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
        lua_pushnil(lua);
        while (lua_next(lua, absolute)) {
            if (++count > 4096) luaL_error(lua, "Lua table exceeds host contract");
            if (lua_type(lua,-1) != LUA_TFUNCTION) {
                jobject key = read_value(bridge,-2,depth+1);
                jobject value = read_value(bridge,-1,depth+1);
                jobject previous = (*env)->CallObjectMethod(env,result,method,key,value);
                if (key) (*env)->DeleteLocalRef(env,key);
                if (value) (*env)->DeleteLocalRef(env,value);
                if (previous) (*env)->DeleteLocalRef(env,previous);
            }
            lua_pop(lua,1);
        }
        (*env)->DeleteLocalRef(env,type); break;
    }
    default: break;
    }
    return result;
}

static int instance(JNIEnv *env, jobject value, const char *name) {
    jclass type = (*env)->FindClass(env,name);
    int result = (*env)->IsInstanceOf(env,value,type);
    (*env)->DeleteLocalRef(env,type);
    return result;
}
static void push_value(Bridge *bridge, jobject value, int depth) {
    JNIEnv *env=bridge->env;lua_State *lua=bridge->lua;
    jclass type; jmethodID method;
    if(!lua_checkstack(lua,8)){luaL_error(lua,"host input stack exceeds contract");return;}
    if (depth>20) {luaL_error(lua,"host input nesting exceeds contract");return;}
    if (!value) {lua_pushnil(lua);return;}
    if (instance(env,value,"java/lang/Boolean")) {
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"booleanValue","()Z");
        lua_pushboolean(lua,(*env)->CallBooleanMethod(env,value,method));(*env)->DeleteLocalRef(env,type);
    } else if (instance(env,value,"java/lang/Number")) {
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"doubleValue","()D");
        lua_pushnumber(lua,(*env)->CallDoubleMethod(env,value,method));(*env)->DeleteLocalRef(env,type);
    } else if (instance(env,value,"java/lang/String")) {
        jmethodID encode=(*env)->GetStaticMethodID(env,bridge->runtime,"encodeString","(Ljava/lang/String;)[B");
        jbyteArray array=(jbyteArray)(*env)->CallStaticObjectMethod(env,bridge->runtime,encode,value);
        push_bytes(bridge,array);(*env)->DeleteLocalRef(env,array);
    } else if (instance(env,value,"dev/combatcontent/runtime/Lua50Runtime$Bytes")) {
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"value","()[B");
        jbyteArray array=(jbyteArray)(*env)->CallObjectMethod(env,value,method);
        push_bytes(bridge,array);(*env)->DeleteLocalRef(env,array);(*env)->DeleteLocalRef(env,type);
    } else if (instance(env,value,"dev/combatcontent/runtime/Lua50Runtime$Function")) {
        jstring name;const char *text;
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"name","()Ljava/lang/String;");
        name=(jstring)(*env)->CallObjectMethod(env,value,method);text=(*env)->GetStringUTFChars(env,name,NULL);
        lua_pushstring(lua,text);lua_pushcclosure(lua,host_call,1);
        (*env)->ReleaseStringUTFChars(env,name,text);(*env)->DeleteLocalRef(env,name);(*env)->DeleteLocalRef(env,type);
    } else if (instance(env,value,"java/util/Map")) {
        jobject entries,iterator; jclass entry_type,iterator_type; jmethodID has_next,next,key,value_method;
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"entrySet","()Ljava/util/Set;");
        entries=(*env)->CallObjectMethod(env,value,method);(*env)->DeleteLocalRef(env,type);
        type=(*env)->FindClass(env,"java/util/Set");method=(*env)->GetMethodID(env,type,"iterator","()Ljava/util/Iterator;");
        iterator=(*env)->CallObjectMethod(env,entries,method);(*env)->DeleteLocalRef(env,type);
        iterator_type=(*env)->FindClass(env,"java/util/Iterator");
        has_next=(*env)->GetMethodID(env,iterator_type,"hasNext","()Z");next=(*env)->GetMethodID(env,iterator_type,"next","()Ljava/lang/Object;");
        entry_type=(*env)->FindClass(env,"java/util/Map$Entry");
        key=(*env)->GetMethodID(env,entry_type,"getKey","()Ljava/lang/Object;");
        value_method=(*env)->GetMethodID(env,entry_type,"getValue","()Ljava/lang/Object;");
        lua_newtable(lua);
        int count=0;
        while ((*env)->CallBooleanMethod(env,iterator,has_next)) {
            if (++count > 4096) luaL_error(lua,"host map exceeds contract");
            jobject entry=(*env)->CallObjectMethod(env,iterator,next);
            jobject k=(*env)->CallObjectMethod(env,entry,key),v=(*env)->CallObjectMethod(env,entry,value_method);
            push_value(bridge,k,depth+1);push_value(bridge,v,depth+1);lua_settable(lua,-3);
            if(k)(*env)->DeleteLocalRef(env,k);if(v)(*env)->DeleteLocalRef(env,v);(*env)->DeleteLocalRef(env,entry);
        }
        (*env)->DeleteLocalRef(env,entries);(*env)->DeleteLocalRef(env,iterator);
        (*env)->DeleteLocalRef(env,iterator_type);(*env)->DeleteLocalRef(env,entry_type);
    } else if (instance(env,value,"java/util/List")) {
        int i,count;
        type=(*env)->GetObjectClass(env,value);method=(*env)->GetMethodID(env,type,"size","()I");
        count=(*env)->CallIntMethod(env,value,method);method=(*env)->GetMethodID(env,type,"get","(I)Ljava/lang/Object;");
        if(count>4096)luaL_error(lua,"host list exceeds contract");
        lua_newtable(lua);
        for(i=0;i<count;i++) {
            jobject item=(*env)->CallObjectMethod(env,value,method,i);
            push_value(bridge,item,depth+1);lua_rawseti(lua,-2,i+1);
            if(item)(*env)->DeleteLocalRef(env,item);
        }
        (*env)->DeleteLocalRef(env,type);
    } else luaL_error(lua,"unsupported host input type");
}

static void budget_hook(lua_State *lua,lua_Debug *debug) {
    Bridge *bridge=context(lua);(void)debug;
    bridge->budget-=1000;
    if(bridge->budget<0||lua_getgccount(lua)>32768){bridge->budget=-1;luaL_error(lua,"Lua dispatch budget exceeded");}
}
static int finish(Bridge *bridge,int status) {
    lua_sethook(bridge->lua,NULL,0,0);
    if(bridge->fault) {
        (*bridge->env)->Throw(bridge->env,bridge->fault);
        (*bridge->env)->DeleteLocalRef(bridge->env,bridge->fault);bridge->fault=NULL;return 0;
    }
    if(status||bridge->budget<0) {fail(bridge->env,lua_tostring(bridge->lua,-1));return 0;}
    return 1;
}

JNIEXPORT jlong JNICALL Java_dev_combatcontent_runtime_Lua50Runtime_openNative(JNIEnv *env,jclass klass,jobject host) {
    Bridge *bridge=(Bridge*)calloc(1,sizeof(Bridge));jclass type;(void)klass;
    if(!bridge)return 0;
    bridge->lua=lua_open();
    if(!bridge->lua){free(bridge);return 0;}
    bridge->env=env;bridge->host=(*env)->NewGlobalRef(env,host);
    bridge->runtime=(*env)->NewGlobalRef(env,klass);
    type=(*env)->GetObjectClass(env,host);bridge->call=(*env)->GetMethodID(env,type,"call","(Ljava/lang/String;Ljava/util/List;)Ljava/lang/Object;");
    (*env)->DeleteLocalRef(env,type);
    lua_pushliteral(bridge->lua,"combatcontent.bridge");lua_pushlightuserdata(bridge->lua,bridge);lua_rawset(bridge->lua,LUA_REGISTRYINDEX);
    luaopen_base(bridge->lua);luaopen_table(bridge->lua);luaopen_string(bridge->lua);luaopen_math(bridge->lua);
    lua_pushnil(bridge->lua);lua_setglobal(bridge->lua,"dofile");lua_pushnil(bridge->lua);lua_setglobal(bridge->lua,"loadfile");
    lua_settop(bridge->lua,0);
    return (jlong)(intptr_t)bridge;
}
JNIEXPORT void JNICALL Java_dev_combatcontent_runtime_Lua50Runtime_closeNative(JNIEnv *env,jclass klass,jlong handle) {
    Bridge *bridge=(Bridge*)(intptr_t)handle;(void)klass;
    lua_close(bridge->lua);(*env)->DeleteGlobalRef(env,bridge->host);(*env)->DeleteGlobalRef(env,bridge->runtime);free(bridge);
}
static int protected_set(lua_State *lua) {
    Bridge *bridge=(Bridge *)lua_touserdata(lua,1);
    lua_settop(lua,0);push_value(bridge,bridge->arguments,0);lua_setglobal(lua,bridge->entry);return 0;
}
JNIEXPORT void JNICALL Java_dev_combatcontent_runtime_Lua50Runtime_setNative(JNIEnv *env,jclass klass,jlong handle,jstring name,jobject value) {
    Bridge *bridge=(Bridge*)(intptr_t)handle;const char *key=(*env)->GetStringUTFChars(env,name,NULL);(void)klass;
    bridge->env=env;bridge->entry=key;bridge->arguments=value;bridge->budget=1000000;
    finish(bridge,lua_cpcall(bridge->lua,protected_set,bridge));lua_settop(bridge->lua,0);
    bridge->arguments=NULL;bridge->entry=NULL;(*env)->ReleaseStringUTFChars(env,name,key);
}
JNIEXPORT void JNICALL Java_dev_combatcontent_runtime_Lua50Runtime_executeNative(JNIEnv *env,jclass klass,jlong handle,jbyteArray bytes,jstring name,jint budget) {
    Bridge *bridge=(Bridge*)(intptr_t)handle;int status;jsize size=(*env)->GetArrayLength(env,bytes);
    jbyte *source=(*env)->GetByteArrayElements(env,bytes,NULL);const char *label=(*env)->GetStringUTFChars(env,name,NULL);(void)klass;
    bridge->env=env;bridge->budget=budget;lua_settop(bridge->lua,0);
    status=luaL_loadbuffer(bridge->lua,(const char*)source,size,label);
    (*env)->ReleaseByteArrayElements(env,bytes,source,JNI_ABORT);(*env)->ReleaseStringUTFChars(env,name,label);
    if(!status){lua_sethook(bridge->lua,budget_hook,LUA_MASKCOUNT,1000);status=lua_pcall(bridge->lua,0,0,0);}
    finish(bridge,status);lua_settop(bridge->lua,0);
}
static int protected_invoke(lua_State *lua) {
    Bridge *bridge=(Bridge *)lua_touserdata(lua,1);JNIEnv *env=bridge->env;jobject arguments=bridge->arguments;
    jclass list=(*env)->FindClass(env,"java/util/List");jmethodID size=(*env)->GetMethodID(env,list,"size","()I");
    jmethodID get=(*env)->GetMethodID(env,list,"get","(I)Ljava/lang/Object;");int count=(*env)->CallIntMethod(env,arguments,size),i,status;
    if(count>4096||!lua_checkstack(lua,count+2))return luaL_error(lua,"host arguments exceed stack contract");
    lua_settop(lua,0);lua_getglobal(lua,bridge->entry);
    for(i=0;i<count;i++){jobject value=(*env)->CallObjectMethod(env,arguments,get,i);push_value(bridge,value,0);if(value)(*env)->DeleteLocalRef(env,value);}
    (*env)->DeleteLocalRef(env,list);lua_sethook(bridge->lua,budget_hook,LUA_MASKCOUNT,1000);
    lua_call(lua,count,1);
    bridge->result=read_value(bridge,-1,0);return 0;
}
JNIEXPORT jobject JNICALL Java_dev_combatcontent_runtime_Lua50Runtime_invokeNative(JNIEnv *env,jclass klass,jlong handle,jstring entry,jobject arguments,jint budget) {
    Bridge *bridge=(Bridge*)(intptr_t)handle;const char *name=(*env)->GetStringUTFChars(env,entry,NULL);(void)klass;
    jobject result=NULL;bridge->env=env;bridge->budget=budget;bridge->entry=name;bridge->arguments=arguments;bridge->result=NULL;
    lua_settop(bridge->lua,0);
    if(finish(bridge,lua_cpcall(bridge->lua,protected_invoke,bridge)))result=bridge->result;
    lua_settop(bridge->lua,0);bridge->entry=NULL;bridge->arguments=NULL;bridge->result=NULL;
    (*env)->ReleaseStringUTFChars(env,entry,name);return result;
}
