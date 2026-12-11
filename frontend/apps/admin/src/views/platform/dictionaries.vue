<script setup lang="ts">
import DictionaryManagement from "@appnexus/configuration/dictionary-management";
import {platformDictionaryApi} from "@/api/platformDictionary";
import {requestErrorMessage} from "@/utils/http";
</script>

<template>
  <DictionaryManagement :api="platformDictionaryApi" :error-text="requestErrorMessage" />
</template>
