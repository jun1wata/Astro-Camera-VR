#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include "ASICamera2.h"
JNIEXPORT jstring JNICALL Java_com_jun1wata_astrocameravr_AsiLiveService_serialId(JNIEnv *env,jclass cls,jint id) {
 (void)cls;
 void *h=dlopen("libASICamera2.so",RTLD_NOW);
 if(!h)return NULL;
 ASI_ERROR_CODE (*read)(int,ASI_SN*) = (ASI_ERROR_CODE(*)(int,ASI_SN*))dlsym(h,"ASIGetSerialNumber");
 ASI_SN sn={{0}}; char out[17]={0};
 int ok=read && read(id,&sn)==ASI_SUCCESS;
 if(ok)for(int i=0;i<8;i++)snprintf(out+(i*2),3,"%02x",sn.id[i]);
 dlclose(h);
 return ok ? (*env)->NewStringUTF(env,out) : NULL;
}