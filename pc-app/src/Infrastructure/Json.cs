using System;
using System.Collections.Generic;
using System.Web.Script.Serialization;

namespace DeskLink.Infrastructure
{
    internal static class Json
    {
        private static readonly JavaScriptSerializer Serializer = new JavaScriptSerializer
        {
            MaxJsonLength = int.MaxValue,
            RecursionLimit = 100
        };

        public static string Serialize(object value)
        {
            lock (Serializer)
            {
                return Serializer.Serialize(value);
            }
        }

        public static Dictionary<string, object> Deserialize(string json)
        {
            if (string.IsNullOrEmpty(json)) return new Dictionary<string, object>();
            lock (Serializer)
            {
                object value = Serializer.DeserializeObject(json);
                return value as Dictionary<string, object> ?? new Dictionary<string, object>();
            }
        }

        public static Dictionary<string, object> Map(object value)
        {
            return value as Dictionary<string, object>;
        }

        public static object[] Array(object value)
        {
            return value as object[] ?? new object[0];
        }

        public static string String(IDictionary<string, object> map, string key, string fallback)
        {
            if (map == null || !map.ContainsKey(key) || map[key] == null) return fallback;
            return Convert.ToString(map[key]);
        }

        public static bool Bool(IDictionary<string, object> map, string key, bool fallback)
        {
            if (map == null || !map.ContainsKey(key) || map[key] == null) return fallback;
            try
            {
                return Convert.ToBoolean(map[key]);
            }
            catch
            {
                return fallback;
            }
        }

        public static int Int(IDictionary<string, object> map, string key, int fallback)
        {
            if (map == null || !map.ContainsKey(key) || map[key] == null) return fallback;
            try
            {
                return Convert.ToInt32(map[key]);
            }
            catch
            {
                return fallback;
            }
        }

        public static double Double(IDictionary<string, object> map, string key, double fallback)
        {
            if (map == null || !map.ContainsKey(key) || map[key] == null) return fallback;
            try
            {
                return Convert.ToDouble(map[key]);
            }
            catch
            {
                return fallback;
            }
        }

        public static int[] IntArray(IDictionary<string, object> map, string key)
        {
            object[] values = Array(map == null ? null : map.ContainsKey(key) ? map[key] : null);
            var result = new int[values.Length];
            for (int i = 0; i < values.Length; i++)
            {
                try
                {
                    result[i] = Convert.ToInt32(values[i]);
                }
                catch
                {
                    result[i] = 0;
                }
            }
            return result;
        }
    }
}
